import java.lang.foreign.*;
import java.lang.invoke.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static java.lang.foreign.ValueLayout.*;

/** Linux x86-64 experimental harness, deliberately separate from production entry point.
 * Run only after abi.c verifies this platform's layouts. Each invocation is a child process.
 */
public final class NativePlayback implements AutoCloseable {
    static final Linker LINK = Linker.nativeLinker();
    static final Arena LIB = Arena.global();
    static final SymbolLookup SYMBOLS = SymbolLookup.libraryLookup(
        "/usr/lib/x86_64-linux-gnu/libmpv.so.2.5.0", LIB);
    static MethodHandle bind(String name, MemoryLayout result, MemoryLayout... args) {
        return LINK.downcallHandle(SYMBOLS.find(name).orElseThrow(),
            result == null ? FunctionDescriptor.ofVoid(args) : FunctionDescriptor.of(result,args));
    }
    static final MethodHandle CREATE=bind("mpv_create",ADDRESS),
        INIT=bind("mpv_initialize",JAVA_INT,ADDRESS),
        DESTROY=bind("mpv_terminate_destroy",null,ADDRESS),
        OPTION=bind("mpv_set_option_string",JAVA_INT,ADDRESS,ADDRESS,ADDRESS),
        COMMAND=bind("mpv_command",JAVA_INT,ADDRESS,ADDRESS),
        EVENT=bind("mpv_wait_event",ADDRESS,ADDRESS,JAVA_DOUBLE),
        ADD=bind("mpv_stream_cb_add_ro",JAVA_INT,ADDRESS,ADDRESS,ADDRESS,ADDRESS),
        API=bind("mpv_client_api_version",JAVA_LONG);
    final Arena arena=Arena.ofShared();
    final MemorySegment handle;
    SeekableByteChannel input;
    final boolean externalInput;
    final ByteBuffer buffer=arena.allocate(32768).asByteBuffer();
    final MemorySegment source=MemorySegment.ofBuffer(buffer);
    final AtomicBoolean cancelled=new AtomicBoolean();
    final CountDownLatch blocked=new CountDownLatch(1), wake=new CountDownLatch(1);
    final AtomicReference<Throwable> failure=new AtomicReference<>();
    final boolean block;
    final Socket stalledTransport;
    long reads, bytes, seeks, opens;
    volatile long closes;
    final AtomicLong cancelAt=new AtomicLong();
    volatile long readExit;
    volatile Thread transportReader;
    final MemorySegment[] callbacks=new MemorySegment[6];
    boolean destroyed;
    static void check(int result) { if(result<0) throw new IllegalStateException("mpv error "+result); }
    MemorySegment stub(String name, Class<?> result, FunctionDescriptor descriptor, Class<?>... args) throws Exception {
        return LINK.upcallStub(MethodHandles.lookup().findVirtual(NativePlayback.class,name,
            MethodType.methodType(result,args)).bindTo(this),descriptor,arena);
    }
    NativePlayback(Path path, boolean block) throws Throwable {
        this(path,block,null,null);
    }
    NativePlayback(Path path, boolean block, Path capture, Socket stalledTransport) throws Throwable {
        this(path,block,capture,stalledTransport,null);
    }
    private NativePlayback(Path path, boolean block, Path capture, Socket stalledTransport,
                           SeekableByteChannel providedInput) throws Throwable {
        this.block=block; this.stalledTransport=stalledTransport;
        externalInput=providedInput!=null;
        handle=(MemorySegment)CREATE.invokeExact();
        if(handle.equals(MemorySegment.NULL)) { arena.close(); throw new IllegalStateException("create"); }
        try {
            input=externalInput?providedInput:FileChannel.open(path,StandardOpenOption.READ);
            callbacks[0]=stub("read",long.class,FunctionDescriptor.of(JAVA_LONG,ADDRESS,ADDRESS,JAVA_LONG),MemorySegment.class,MemorySegment.class,long.class);
            callbacks[1]=stub("seek",long.class,FunctionDescriptor.of(JAVA_LONG,ADDRESS,JAVA_LONG),MemorySegment.class,long.class);
            callbacks[2]=stub("size",long.class,FunctionDescriptor.of(JAVA_LONG,ADDRESS),MemorySegment.class);
            callbacks[3]=stub("closed",void.class,FunctionDescriptor.ofVoid(ADDRESS),MemorySegment.class);
            callbacks[4]=stub("cancel",void.class,FunctionDescriptor.ofVoid(ADDRESS),MemorySegment.class);
            callbacks[5]=stub("open",int.class,FunctionDescriptor.of(JAVA_INT,ADDRESS,ADDRESS,ADDRESS),MemorySegment.class,MemorySegment.class,MemorySegment.class);
            option("config","no"); option("load-scripts","no"); option("ytdl","no");
            option("terminal","no"); option("vid","no"); option("ao",capture==null?"null":"pcm");
            String gapless=System.getProperty("experiment.gapless");
            if(gapless!=null) option("gapless-audio",gapless);
            if(Boolean.getBoolean("experiment.untimed")) option("ao-null-untimed","yes");
            if(capture!=null) {
                option("ao-pcm-file",capture.toAbsolutePath().toString());
                option("audio-format","s16");
                option("pause","yes");
            }
            option("cache","no"); option("demuxer-max-bytes","1048576");
            check((int)INIT.invokeExact(handle));
            check((int)ADD.invokeExact(handle,arena.allocateFrom("owned"),MemorySegment.NULL,callbacks[5]));
        } catch(Throwable t) {
            try { close(); } catch(Exception cleanup) { t.addSuppressed(cleanup); }
            throw t;
        }
    }
    void option(String key,String value) throws Throwable {
        try(Arena a=Arena.ofConfined()) { check((int)OPTION.invokeExact(handle,a.allocateFrom(key),a.allocateFrom(value))); }
    }
    void command(String... words) throws Throwable {
        try(Arena a=Arena.ofConfined()) {
            MemorySegment args=a.allocate(ADDRESS,words.length+1);
            for(int i=0;i<words.length;i++) args.setAtIndex(ADDRESS,i,a.allocateFrom(words[i]));
            args.setAtIndex(ADDRESS,words.length,MemorySegment.NULL);
            check((int)COMMAND.invokeExact(handle,args));
        }
    }
    int open(MemorySegment userdata,MemorySegment uri,MemorySegment info) {
        try {
            if(opens!=closes) return -13; // This bounded harness supports one stream at a time.
            input.position(0);
            cancelled.set(false); opens++;
            MemorySegment s=info.reinterpret(48);
            s.set(ADDRESS,0,MemorySegment.NULL);
            for(int i=0;i<5;i++) s.set(ADDRESS,8L*(i+1),callbacks[i]);
            return 0;
        } catch(Throwable t) { failure.compareAndSet(null,t); return -13; }
    }
    long read(MemorySegment cookie,MemorySegment destination,long requested) {
        try {
            reads++;
            if(stalledTransport!=null) {
                transportReader=Thread.currentThread();
                blocked.countDown();
                try {
                    throw new IllegalStateException("Stalled transport returned " + stalledTransport.getInputStream().read());
                } catch(SocketException e) {
                    if(!cancelled.get()) throw e;
                    readExit=System.nanoTime();
                    return -1;
                }
            }
            if(block) { blocked.countDown(); wake.await(); }
            if(cancelled.get()) { readExit=System.nanoTime(); return -1; }
            int count=(int)Math.min(requested,buffer.capacity());
            if(count<0) return -1;
            buffer.clear().limit(count);
            int n=input.read(buffer);
            if(n<0) return 0;
            MemorySegment.copy(source,0,destination.reinterpret(n),0,n);
            bytes+=n; return n;
        } catch(Throwable t) { failure.compareAndSet(null,t); return -1; }
    }
    long seek(MemorySegment cookie,long offset) {
        try {
            if(cancelled.get() || offset<0 || offset>input.size()) return -1;
            input.position(offset);
            seeks++;
            return offset;
        }
        catch(Throwable t) { failure.compareAndSet(null,t); return -1; }
    }
    long size(MemorySegment cookie) {
        try { return input.size(); } catch(Throwable t) { failure.compareAndSet(null,t); return -1; }
    }
    void closed(MemorySegment cookie) {
        try { closes++; } catch(Throwable t) { failure.compareAndSet(null,t); }
    }
    void cancel(MemorySegment cookie) {
        try {
            cancelAt.compareAndSet(0,System.nanoTime());
            cancelled.set(true);
            if(stalledTransport!=null) stalledTransport.close();
            if(externalInput) input.close();
            wake.countDown();
        }
        catch(Throwable t) { failure.compareAndSet(null,t); }
    }
    public static void captureChannel(SeekableByteChannel input, Path capture) throws Throwable {
        if((long)API.invokeExact()!=131077L) throw new IllegalStateException("API mismatch");
        try(NativePlayback p=new NativePlayback(null,false,capture,null,input)) {
            p.command("loadfile","owned://fixture");
            p.await(8);
            p.command("set","pause","no");
            p.await(7);
            if(p.closes!=1 || p.opens!=1 || p.failure.get()!=null) {
                throw new IllegalStateException("capture callback ownership/failure",p.failure.get());
            }
        }
    }
    void await(int wanted) throws Throwable {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(System.nanoTime()<deadline) {
            MemorySegment e=((MemorySegment)EVENT.invokeExact(handle,0.1d)).reinterpret(24);
            int id=e.get(JAVA_INT,0);
            if(id==7) {
                MemorySegment end=e.get(ADDRESS,16).reinterpret(8);
                if(end.get(JAVA_INT,4)<0) throw new IllegalStateException("decode failure "+end.get(JAVA_INT,4));
                if(end.get(JAVA_INT,0)!=0) throw new IllegalStateException("unexpected end reason "+end.get(JAVA_INT,0));
            }
            if(id==wanted) return;
        }
        throw new IllegalStateException("event timeout "+wanted);
    }
    public void close() throws Exception {
        if(destroyed) return;
        destroyed=true;
        try { DESTROY.invokeExact(handle); }
        catch(Throwable t) { throw new IllegalStateException(t); }
        try { if(input!=null) input.close(); } finally { arena.close(); }
    }
    static long count(String dir) throws Exception { try(var s=Files.list(Path.of(dir))) { return s.count(); } }
    static String rss() throws Exception {
        return Files.readAllLines(Path.of("/proc/self/status")).stream().filter(s->s.startsWith("VmRSS:")).findFirst().orElse("unknown");
    }
    void awaitTransportRead() throws InterruptedException {
        if(!blocked.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("transport read not entered");
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
        while(System.nanoTime()<deadline) {
            for(StackTraceElement frame:transportReader.getStackTrace()) {
                if(frame.getClassName().equals("sun.nio.ch.SocketDispatcher") &&
                    frame.getMethodName().equals("read0")) return;
            }
            Thread.sleep(1);
        }
        throw new IllegalStateException("transport reader did not reach native socket read");
    }
    public static void main(String[] args) throws Throwable {
        if((long)API.invokeExact()!=131077L) throw new IllegalStateException("API mismatch");
        Path fixture=Path.of(args[0]).toAbsolutePath();
        String mode=args[1];
        if(mode.equals("capture")) {
            try(NativePlayback p=new NativePlayback(fixture,false,Path.of(args[2]),null)) {
                p.command("loadfile","owned://fixture");
                p.await(8); // FILE_LOADED while paused
                p.command("seek",args[3],"absolute+exact");
                p.command("set","pause","no");
                p.await(7);
                if(p.closes!=1 || p.opens!=1 || p.failure.get()!=null) {
                    throw new IllegalStateException("capture callback ownership/failure",p.failure.get());
                }
            }
            return;
        }
        if(mode.equals("transport-cancel")) {
            InetAddress loopback=InetAddress.getLoopbackAddress();
            try(ServerSocket listener=new ServerSocket(0,1,loopback);
                Socket client=new Socket(loopback,listener.getLocalPort());
                Socket peer=listener.accept()) {
                NativePlayback p=new NativePlayback(fixture,false,null,client);
                try(p) {
                    p.command("loadfile","owned://fixture");
                    p.awaitTransportRead();
                }
                if(!client.isClosed() || p.closes!=1 || p.opens!=1 || p.failure.get()!=null ||
                    p.cancelAt.get()==0 || p.readExit<p.cancelAt.get() || peer.getInputStream().read()!=-1) {
                    throw new IllegalStateException("transport cancellation failed",p.failure.get());
                }
                System.out.printf("loopback socket cancellation read_exit_ms=%.3f%n",(p.readExit-p.cancelAt.get())/1e6);
            }
            return;
        }
        int iterations=args.length>2?Integer.parseInt(args[2]):5;
        boolean persistent=mode.equals("persistent");
        try(NativePlayback shared=persistent?new NativePlayback(fixture,false):null) {
            for(int iteration=0;iteration<iterations;iteration++) {
                runCycle(fixture,mode,iteration,shared);
            }
        }
        System.out.printf("after_destroy rss=%s fds=%d threads=%d%n",rss(),count("/proc/self/fd"),count("/proc/self/task"));
        if(Boolean.getBoolean("experiment.trim")) {
            MethodHandle trim=LINK.downcallHandle(LINK.defaultLookup().find("malloc_trim").orElseThrow(),
                FunctionDescriptor.of(JAVA_INT,JAVA_LONG));
            int result=(int)trim.invokeExact(0L);
            System.out.printf("after_malloc_trim result=%d rss=%s%n",result,rss());
        }
    }

    static void runCycle(Path fixture,String mode,int iteration,NativePlayback shared) throws Throwable {
        long cpu=ProcessHandle.current().info().totalCpuDuration().orElseThrow().toNanos();
        long start=System.nanoTime(), startup=0, seekTime=0;
        NativePlayback p=shared!=null?shared:new NativePlayback(fixture,mode.equals("cancel"));
        long initialized=System.nanoTime();
        long previousOpens=p.opens, previousReads=p.reads, previousBytes=p.bytes, previousSeeks=p.seeks;
        try(NativePlayback owned=shared==null?p:null) {
            p.command("loadfile", mode.equals("local")?fixture.toString():"owned://fixture");
            if(p.block) {
                if(!p.blocked.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("read not blocked");
                // Native destruction must invoke cancel and join the blocked callback.
            } else {
                p.await(21); startup=System.nanoTime()-initialized; // PLAYBACK_RESTART
                if(!mode.equals("stream")) {
                    long seekStart=System.nanoTime();
                    p.command("seek","1.0","absolute+exact"); p.await(21);
                    seekTime=System.nanoTime()-seekStart;
                }
                p.await(7);
            }
        }
        long expectedOpens=previousOpens+(mode.equals("local")?0:1);
        if(p.closes!=expectedOpens || p.opens!=expectedOpens || p.failure.get()!=null) throw new IllegalStateException("callback ownership/failure",p.failure.get());
        if(mode.equals("stream") && p.bytes-previousBytes<Files.size(fixture)) throw new IllegalStateException("incomplete stream");
        if(p.block && (p.cancelAt.get()==0 || p.readExit<p.cancelAt.get())) throw new IllegalStateException("cancellation missing");
        System.out.printf("mode=%s iteration=%d init_ms=%.3f startup_ms=%.3f seek_ms=%.3f cancel_read_ms=%.3f total_ms=%.3f reads=%d bytes=%d byte_seeks=%d opens=%d closes=%d buffer=%d heap=%d rss=%s fds=%d threads=%d cpu_ms=%.3f%n",
            mode,iteration,(initialized-start)/1e6,startup/1e6,seekTime/1e6,p.block?(p.readExit-p.cancelAt.get())/1e6:0,
            (System.nanoTime()-start)/1e6,p.reads-previousReads,p.bytes-previousBytes,p.seeks-previousSeeks,p.opens,p.closes,p.buffer.capacity(),
            Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory(),rss(),count("/proc/self/fd"),count("/proc/self/task"),
            (ProcessHandle.current().info().totalCpuDuration().orElseThrow().toNanos()-cpu)/1e6);
    }
}

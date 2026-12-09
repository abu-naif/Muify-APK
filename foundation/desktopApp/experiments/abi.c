#include <mpv/client.h>
#include <mpv/stream_cb.h>
#include <stddef.h>
#include <stdio.h>
#define FIELD(t,f) printf(#t "." #f "=%zu\n", offsetof(t,f))
int main(void) {
 printf("header_api=%lu runtime_api=%lu pointer=%zu int=%zu int64=%zu stream=%zu align=%zu event=%zu\n",(unsigned long)MPV_CLIENT_API_VERSION,mpv_client_api_version(),sizeof(void*),sizeof(int),sizeof(int64_t),sizeof(mpv_stream_cb_info),_Alignof(mpv_stream_cb_info),sizeof(mpv_event));
 FIELD(mpv_stream_cb_info,cookie); FIELD(mpv_stream_cb_info,read_fn); FIELD(mpv_stream_cb_info,seek_fn); FIELD(mpv_stream_cb_info,size_fn); FIELD(mpv_stream_cb_info,close_fn); FIELD(mpv_stream_cb_info,cancel_fn);
 FIELD(mpv_event,event_id); FIELD(mpv_event,error); FIELD(mpv_event,data);
 return MPV_CLIENT_API_VERSION != mpv_client_api_version();
}

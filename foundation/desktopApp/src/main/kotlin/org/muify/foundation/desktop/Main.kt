package org.muify.foundation.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.muify.foundation.shared.FoundationScreen

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Muify") {
        FoundationScreen()
    }
}

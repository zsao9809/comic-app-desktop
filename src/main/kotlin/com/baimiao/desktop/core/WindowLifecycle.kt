package com.baimiao.desktop.core

/** Closing the window hides to the tray only when downloads can continue there and the user is not quitting. */
fun shouldHideToTrayOnClose(
    trayAvailable: Boolean,
    hasActiveDownloads: Boolean,
    quitting: Boolean,
): Boolean = !quitting && trayAvailable && hasActiveDownloads

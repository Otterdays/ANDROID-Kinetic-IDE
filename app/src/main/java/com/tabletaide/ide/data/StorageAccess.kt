package com.tabletaide.ide.data

import android.os.Build
import android.os.Environment

/** `isExternalStorageManager` only exists from API 30; calling it below that crashes the app. */
fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

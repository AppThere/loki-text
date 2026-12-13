package com.appthere.loki.text.engine

import com.appthere.loki.kit.JnaSession
import com.appthere.loki.kit.NativeSession

// Desktop: -Dloki.lib=<dir with libloki_ffi>. Android: the .so is in jniLibs, found by name.
internal actual fun nativeSession(): NativeSession = JnaSession("loki_ffi")

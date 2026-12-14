package com.iduanju.jiebudiao.tvbox.runtime

import android.content.Context
import com.iduanju.jiebudiao.core.tvbox.PyEngine

/** Build without the embedded Python (`-Pidj.python=false`). */
object PyRuntime {
    const val INCLUDED = false
    @Suppress("UNUSED_PARAMETER") fun create(ctx: Context): PyEngine? = null
}

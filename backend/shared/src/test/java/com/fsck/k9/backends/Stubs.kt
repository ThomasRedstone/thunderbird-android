package com.fsck.k9.backends

import java.lang.reflect.Proxy

/** Creates an instance of [T] whose methods all throw when called; for collaborators a test never exercises. */
internal inline fun <reified T : Any> unusedStub(): T {
    return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        throw UnsupportedOperationException("Unexpected call to ${T::class.java.simpleName}.${method.name}")
    } as T
}

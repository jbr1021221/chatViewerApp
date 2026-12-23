package com.messengerviewer

import android.view.Menu
import android.view.MenuItem
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationMenuSafetyTest {
    @Test fun absentToolbarItemIsIgnoredWhenInstagramUsesItsHeaderMenu() {
        val emptyMenu = proxy<Menu> { method ->
            when (method.name) {
                "findItem" -> null
                else -> defaultValue(method.returnType)
            }
        }
        var updates = 0

        emptyMenu.updateItemIfPresent(1) { updates++ }

        assertEquals(0, updates)
    }

    @Test fun presentToolbarItemIsUpdated() {
        val item = proxy<MenuItem> { method -> defaultValue(method.returnType) }
        val menu = proxy<Menu> { method ->
            if (method.name == "findItem") item else defaultValue(method.returnType)
        }
        var updates = 0

        menu.updateItemIfPresent(1) { updates++ }

        assertEquals(1, updates)
    }

    private inline fun <reified T> proxy(crossinline answer: (java.lang.reflect.Method) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            answer(method)
        } as T

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> 0.toChar()
        else -> null
    }
}

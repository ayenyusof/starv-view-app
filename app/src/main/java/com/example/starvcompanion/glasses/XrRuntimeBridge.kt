package com.example.starvcompanion.glasses

import android.content.Context
import android.util.Log

/**
 * Мост к системному XR-рантайму Flyme/Meizu.
 *
 * DoF-режим (экран «закреплён в пространстве» / «следит за головой»)
 * НЕ управляется HID-командами очков — это рендер на стороне телефона.
 * Оригинальное приложение делает это через com.xjmz.openxr.ctrl.dof.DOFCtrlBinder
 * (+ RuntimeCtrl, OpenXR-рантайм с XRT_MYVU_* env, ZMQ-эндпоинты).
 *
 * Эти классы отсутствуют в самом XAPK MYVU AR — они живут в системном
 * фреймворке Meizu/Flyme. Поэтому:
 *  - на Meizu-телефоне мост находит класс и DoF реально работает;
 *  - на любом другом телефоне 3DoF недоступен в принципе (как и в самом
 *    оригинальном приложении) — честно показываем это в UI.
 */
object XrRuntimeBridge {

    private const val TAG = "XrRuntimeBridge"
    private const val DOF_BINDER_CLASS = "com.xjmz.openxr.ctrl.dof.DOFCtrlBinder"
    private const val RUNTIME_CTRL_CLASS = "com.xjmz.openxr.ctrl.runtime.RuntimeCtrl"

    /** Класс DOFCtrlBinder найден в system classpath (Meizu/Flyme). */
    val available: Boolean by lazy {
        runCatching { Class.forName(DOF_BINDER_CLASS) }.isSuccess
    }

    /** Класс RuntimeCtrl найден (полный OpenXR-рантайм в системе). */
    val runtimeAvailable: Boolean by lazy {
        runCatching { Class.forName(RUNTIME_CTRL_CLASS) }.isSuccess
    }

    private var binder: Any? = null
    private var binderClass: Class<*>? = null

    /** Инициализация DOFCtrlBinder (как new DOFCtrlBinder() + init(ctx)). */
    fun init(context: Context): Boolean {
        if (!available) return false
        if (binder != null) return true
        return runCatching {
            val cls = Class.forName(DOF_BINDER_CLASS)
            binderClass = cls
            binder = cls.getDeclaredConstructor().newInstance()
            cls.getMethod("init", Context::class.java)
                .invoke(binder, context.applicationContext)
            Log.i(TAG, "DOFCtrlBinder инициализирован через рефлексию")
            true
        }.onFailure {
            Log.w(TAG, "DOFCtrlBinder init не удался: ${it.message}")
        }.getOrDefault(false)
    }

    /**
     * Переключение DoF-режима: true = hover (3DoF, экран закреплён),
     * false = follow_head (0DoF, экран следует за головой).
     * Возвращает false, если рантайм недоступен.
     */
    fun setDofType(hover: Boolean): Boolean {
        val b = binder ?: return false
        val cls = binderClass ?: return false
        return runCatching {
            cls.getMethod("setDofType", String::class.java)
                .invoke(b, if (hover) "hover" else "follow_head")
            true
        }.onFailure {
            Log.w(TAG, "setDofType не удался: ${it.message}")
        }.getOrDefault(false)
    }

    fun destroy() {
        val b = binder ?: return
        runCatching { binderClass?.getMethod("destroy")?.invoke(b) }
        binder = null
        binderClass = null
    }
}

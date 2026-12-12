@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Rect
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsUnitHelpersAndSqliteSuite: JestSuiteNode = jestSuite("WindowsUnitHelpersAndSqliteTest") {

    it("windowsUiTimerSchedulesClearsAndDisposesCleanly") {
        val timer = WindowsUiTimerNativeImpl()
        var oneshotCount = 0
        var intervalCount = 0

        val id1 = timer.setTimeout(50) { oneshotCount++ }
        val id2 = timer.setInterval(30) { intervalCount++ }
        val id3 = timer.setTimeout(20) { oneshotCount += 10 }
        expect(id1 > 0 && id2 > 0 && id3 > 0).toBe(true)

        timer.clearTimer(id3)
        timer.advanceTimeBy(65)
        expect(oneshotCount).toBe(1)
        expect(intervalCount).toBe(2)

        timer.clearAllTimers()
        timer.advanceTimeBy(100)
        expect(intervalCount).toBe(2)

        timer.dispose()
        expect(timer.isDisposed).toBe(true)
    }

    it("windowsSqliteBindingsExecutesPreparedStatementsAndReadsTypedColumns") {
        val db = WindowsSqliteBindings.openV2(":memory:")
        try {
            val createStmt = WindowsSqliteBindings.prepareV2(
                db,
                "CREATE TABLE items (id INTEGER PRIMARY KEY, name TEXT, score REAL, raw BLOB, note TEXT)"
            )
            expect(WindowsSqliteBindings.step(createStmt)).toBe(WindowsSqliteBindings.SQLITE_DONE)
            WindowsSqliteBindings.finalize(createStmt)

            val insertStmt = WindowsSqliteBindings.prepareV2(
                db,
                "INSERT INTO items (id, name, score, raw, note) VALUES (?, ?, ?, ?, ?)"
            )
            WindowsSqliteBindings.bindInt64(insertStmt, 1, 42L)
            WindowsSqliteBindings.bindText(insertStmt, 2, "alpha")
            WindowsSqliteBindings.bindDouble(insertStmt, 3, 3.5)
            WindowsSqliteBindings.bindBlob(insertStmt, 4, byteArrayOf(7, 8, 9))
            WindowsSqliteBindings.bindNull(insertStmt, 5)
            expect(WindowsSqliteBindings.step(insertStmt)).toBe(WindowsSqliteBindings.SQLITE_DONE)
            WindowsSqliteBindings.finalize(insertStmt)
            expect(WindowsSqliteBindings.changes(db)).toBe(1)

            val selectStmt = WindowsSqliteBindings.prepareV2(
                db,
                "SELECT id, name, score, raw, note FROM items"
            )
            expect(WindowsSqliteBindings.columnCount(selectStmt)).toBe(5)
            expect(WindowsSqliteBindings.columnName(selectStmt, 1)).toBe("name")
            expect(WindowsSqliteBindings.step(selectStmt)).toBe(WindowsSqliteBindings.SQLITE_ROW)

            expect(WindowsSqliteBindings.columnType(selectStmt, 0)).toBe(WindowsSqliteBindings.SQLITE_INTEGER)
            expect(WindowsSqliteBindings.columnInt64(selectStmt, 0)).toBe(42L)
            expect(WindowsSqliteBindings.columnType(selectStmt, 1)).toBe(WindowsSqliteBindings.SQLITE_TEXT)
            expect(WindowsSqliteBindings.columnText(selectStmt, 1)).toBe("alpha")
            expect(WindowsSqliteBindings.columnType(selectStmt, 2)).toBe(WindowsSqliteBindings.SQLITE_FLOAT)
            expect(WindowsSqliteBindings.columnDouble(selectStmt, 2)).toBe(3.5)
            expect(WindowsSqliteBindings.columnType(selectStmt, 3)).toBe(WindowsSqliteBindings.SQLITE_BLOB)
            expect(WindowsSqliteBindings.columnBlob(selectStmt, 3).toList()).toEqual(listOf(7.toByte(), 8.toByte(), 9.toByte()))
            expect(WindowsSqliteBindings.columnType(selectStmt, 4)).toBe(WindowsSqliteBindings.SQLITE_NULL)

            expect(WindowsSqliteBindings.step(selectStmt)).toBe(WindowsSqliteBindings.SQLITE_DONE)
            WindowsSqliteBindings.finalize(selectStmt)
        } finally {
            WindowsSqliteBindings.closeV2(db)
        }
    }

    it("win32OverflowScrollControllerAndRetainedPaintCacheManageState") {
        val handle = Win32HwndHandle(win32ClassName = "GenericUiTestContainer", nativePointer = null).apply {
            bounds = Rect(0, 0, 100, 80)
        }
        val container = DesktopBaseContainerNativeImpl(handle, "container")
        val controller = Win32OverflowScrollController(container)

        controller.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.SCROLL)
        expect(controller.currentOverflowX()).toBe(OverflowBehavior.AUTO)
        expect(controller.currentOverflowY()).toBe(OverflowBehavior.SCROLL)
        expect(controller.clipsOverflow()).toBe(true)

        controller.updateOverflowMetrics(viewW = 100, viewH = 80, nextContentW = 240, nextContentH = 260)
        expect(controller.setScrollPosition(30, 50)).toBe(true)
        expect(controller.currentScrollX()).toBe(30)
        expect(controller.currentScrollY()).toBe(50)

        // Switching to VISIBLE clears stored scroll offsets
        controller.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.VISIBLE)
        expect(controller.clipsOverflow()).toBe(false)
        expect(controller.currentScrollX()).toBe(0)
        expect(controller.currentScrollY()).toBe(0)

        Win32RetainedControlPaintCache.invalidate(null)
        Win32RetainedControlPaintCache.invalidateAll()
    }
}

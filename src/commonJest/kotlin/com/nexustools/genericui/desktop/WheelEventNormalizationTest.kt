package com.nexustools.genericui.desktop

import com.nexustools.genericui.event.WheelEvent
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wheelEventNormalizationSuite: JestSuiteNode = jestSuite("WheelEventNormalizationTest") {

    it("normalizes pixel, line, and page wheel deltas while preserving 9-arg compatibility") {
        // Legacy 9-arg constructor compatibility
        val legacy = WheelEvent(
            x = 12f,
            y = 24f,
            deltaX = 4f,
            deltaY = -32f,
            deltaZ = 0f,
            shiftKey = true,
            ctrlKey = false,
            altKey = true,
            metaKey = false
        )
        expect(legacy.deltaMode).toEqual(WheelEvent.DeltaMode.PIXEL)
        expect(legacy.isPinchGesture).toBe(false)
        expect(legacy.magnification).toEqual(0f)
        expect(legacy.pixelDeltaX).toEqual(4f)
        expect(legacy.pixelDeltaY).toEqual(-32f)
        expect(legacy.altKey).toBe(true)

        // Line delta mode
        val lineEvent = WheelEvent(
            x = 10f,
            y = 20f,
            deltaX = 2f,
            deltaY = -3f,
            deltaMode = WheelEvent.DeltaMode.LINE
        )
        expect(lineEvent.pixelDeltaX).toEqual(2f * WheelEvent.DEFAULT_LINE_HEIGHT_PX)
        expect(lineEvent.pixelDeltaY).toEqual(-3f * WheelEvent.DEFAULT_LINE_HEIGHT_PX)
        expect(lineEvent.normalizedDeltaY(lineHeightPx = 24f)).toEqual(-72f)

        // Page delta mode
        val pageEvent = WheelEvent(
            x = 0f,
            y = 0f,
            deltaX = 0f,
            deltaY = 1f,
            deltaMode = WheelEvent.DeltaMode.PAGE
        )
        expect(pageEvent.pixelDeltaY).toEqual(WheelEvent.DEFAULT_PAGE_HEIGHT_PX)
        expect(pageEvent.normalizedDeltaY(pageHeightPx = 600f)).toEqual(600f)

        // DOM deltaMode mapping & non-finite safety
        expect(WheelEvent.fromDomDeltaMode(0)).toEqual(WheelEvent.DeltaMode.PIXEL)
        expect(WheelEvent.fromDomDeltaMode(1)).toEqual(WheelEvent.DeltaMode.LINE)
        expect(WheelEvent.fromDomDeltaMode(2)).toEqual(WheelEvent.DeltaMode.PAGE)
        expect(WheelEvent.normalizeDelta(Float.NaN, WheelEvent.DeltaMode.LINE)).toEqual(0f)

        // Pinch gesture payload + preventDefault/stopPropagation
        val pinch = WheelEvent(
            x = 50f,
            y = 60f,
            deltaX = 0f,
            deltaY = -12f,
            ctrlKey = true,
            isPinchGesture = true,
            magnification = 0.1f
        )
        expect(pinch.isPinchGesture).toBe(true)
        expect(pinch.ctrlKey).toBe(true)
        expect(pinch.magnification).toEqual(0.1f)
        expect(pinch.isDefaultPrevented).toBe(false)
        pinch.preventDefault()
        expect(pinch.isDefaultPrevented).toBe(true)
        pinch.stopPropagation()
        expect(pinch.isPropagationStopped).toBe(true)
    }
}

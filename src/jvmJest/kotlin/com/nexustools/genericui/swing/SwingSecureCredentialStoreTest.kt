package com.nexustools.genericui.swing

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.util.SecureCredentialStore
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingSecureCredentialStoreSuite: JestSuiteNode = jestSuite("SwingSecureCredentialStoreTest") {
    it("reports unavailable and throws UnsupportedBackendCapabilityException on SwingNativeFactory") {
        val factory = SwingNativeFactory()
        expect(factory.supportsSecureCredentialStore).toBe(false)

        val store = SecureCredentialStore("GenericUI.SwingTest", factory = factory)
        expect(store.isAvailable).toBe(false)

        var getThrew = false
        try {
            store.get("api-key")
        } catch (_: UnsupportedBackendCapabilityException) {
            getThrew = true
        }
        expect(getThrew).toBe(true)

        var setThrew = false
        try {
            store.set("api-key", "secret")
        } catch (_: UnsupportedBackendCapabilityException) {
            setThrew = true
        }
        expect(setThrew).toBe(true)

        var deleteThrew = false
        try {
            store.delete("api-key")
        } catch (_: UnsupportedBackendCapabilityException) {
            deleteThrew = true
        }
        expect(deleteThrew).toBe(true)
        store.dispose()
    }
}

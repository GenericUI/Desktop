package com.nexustools.genericui.macos

import com.nexustools.genericui.util.SecureCredentialStore
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import platform.posix.getpid

@JestSuite
val macosSecureCredentialStoreSuite: JestSuiteNode = jestSuite("MacosSecureCredentialStoreTest") {
    it("performs Apple Keychain SecItem round-trip on macOS") {
        val factory = MacosNativeFactory()
        expect(factory.supportsSecureCredentialStore).toBe(true)

        val service = "GenericUI.MacosKeychainTest.${getpid()}"
        val account = "openai-key"
        val store = SecureCredentialStore(serviceName = service, factory = factory)
        expect(store.isAvailable).toBe(true)

        try {
            expect(store.get(account)).toBeNull()
            expect(store.delete(account)).toBe(false)

            store.set(account, "sk-macos-initial")
            expect(store.get(account)).toBe("sk-macos-initial")

            store.set(account, "sk-macos-rotated")
            expect(store.get(account)).toBe("sk-macos-rotated")

            expect(store.delete(account)).toBe(true)
            expect(store.get(account)).toBeNull()
            expect(store.delete(account)).toBe(false)
        } finally {
            store.delete(account)
            store.dispose()
        }
    }
}

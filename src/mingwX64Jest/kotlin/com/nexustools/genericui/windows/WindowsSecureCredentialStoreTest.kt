@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.util.SecureCredentialStore
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.posix.getpid
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW

@JestSuite
val windowsSecureCredentialStoreSuite: JestSuiteNode = jestSuite("WindowsSecureCredentialStoreTest") {
    it("performs real Win32 CredWriteW, CredReadW, and CredDeleteW round-trip") {
        val factory = WindowsNativeFactory()
        expect(factory.supportsSecureCredentialStore).toBe(true)

        val service = "GenericUI.WinCredTest.${getpid()}"
        val account = "openai-key"
        val store = SecureCredentialStore(serviceName = service, factory = factory)
        expect(store.isAvailable).toBe(true)

        try {
            expect(store.get(account)).toBeNull()
            expect(store.delete(account)).toBe(false)

            store.set(account, "sk-win-initial-\u00e9-\u2603")
            expect(store.get(account)).toBe("sk-win-initial-\u00e9-\u2603")

            // Verify the credential exists directly in Win32 Credential Manager under "<service>/<account>".
            val advapi32 = LoadLibraryW("advapi32.dll")
            expect(advapi32).toBeNotNull()
            val credReadW = GetProcAddress(advapi32, "CredReadW")!!
                .reinterpret<CFunction<(CPointer<UShortVar>?, UInt, UInt, CPointer<COpaquePointerVar>?) -> Int>>()
            val credFree = GetProcAddress(advapi32, "CredFree")!!
                .reinterpret<CFunction<(COpaquePointer?) -> Unit>>()
            memScoped {
                val credPtrVar = alloc<COpaquePointerVar>()
                val ok = credReadW.invoke("$service/$account".wcstr.ptr, 1u, 0u, credPtrVar.ptr)
                expect(ok != 0).toBe(true)
                credPtrVar.value?.let { credFree.invoke(it) }
            }

            store.set(account, "sk-win-rotated")
            expect(store.get(account)).toBe("sk-win-rotated")

            store.set(account, "")
            expect(store.get(account)).toBe("")

            expect(store.delete(account)).toBe(true)
            expect(store.get(account)).toBeNull()
            expect(store.delete(account)).toBe(false)
        } finally {
            store.delete(account)
            store.dispose()
        }
    }
}

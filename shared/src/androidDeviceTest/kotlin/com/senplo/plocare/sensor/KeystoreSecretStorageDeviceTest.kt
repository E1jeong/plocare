package com.senplo.plocare.sensor

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The real Android Keystore; it needs no sensor. */
@RunWith(AndroidJUnit4::class)
class KeystoreSecretStorageDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val storage = KeystoreSecretStorage(context, NAME)

    @After
    fun cleanUp() = storage.delete()

    @Test
    fun onlyTheCiphertextIsInTheFile() {
        assertNull(storage.read())
        storage.write("dummy-code")
        storage.write("dummy-code-2")
        assertEquals("dummy-code-2", KeystoreSecretStorage(context, NAME).read())
        val file = context.getSharedPreferences(NAME, Context.MODE_PRIVATE).all
        assertFalse(file.values.any { "dummy" in it.toString() })
        storage.delete()
        assertNull(storage.read())
    }

    @Test
    fun aLostKeyCountsAsNoCode(): Unit = runBlocking {
        val label = SensorLabel("SENPLO_00000A", "0000000a")
        val codes = SensorCodeStore(storage)
        codes.save(label, "p1", listOf(label.name))
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(NAME)
        assertNull(codes.find("p1", listOf(label.name)))
        codes.save(label, "p1", listOf(label.name))
        assertEquals(label, codes.find("p1", listOf(label.name)))
    }

    private companion object {
        const val NAME = "plocare.sensorcodes.test"
    }
}

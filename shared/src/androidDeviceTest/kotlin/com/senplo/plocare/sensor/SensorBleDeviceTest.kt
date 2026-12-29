package com.senplo.plocare.sensor

import android.Manifest
import android.content.pm.PackageManager
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Runs the app's sensor client against a powered board running firmware `0.2.0`. Skipped unless the label
 * values are passed as runner arguments (the PoP is a device secret; never commit it):
 * `gradlew :shared:connectedAndroidDeviceTest -Pandroid.testInstrumentationRunnerArguments.sensorName=SENPLO_XXXXXX
 * -Pandroid.testInstrumentationRunnerArguments.sensorPop=<pop>`
 */
@RunWith(AndroidJUnit4::class)
class SensorBleDeviceTest {
    private val args = InstrumentationRegistry.getArguments()
    private val name = args.getString("sensorName").orEmpty()
    private val pop = args.getString("sensorPop").orEmpty()

    // Base64 so that `adb shell am instrument -e` passes any characters unchanged.
    private val wifiSsid = args.getString("wifiSsidB64")?.let(::decodeBase64)
    private val wifiPassword = args.getString("wifiPasswordB64")?.let(::decodeBase64)

    @Before
    fun grantBluetooth() {
        assumeTrue("sensorName and sensorPop runner arguments not set", name.isNotEmpty() && pop.isNotEmpty())
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pkg = instrumentation.targetContext.packageName
        // Already granted (e.g. `adb shell pm grant`) needs no UiAutomation, which another automation client may hold.
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            .filter { instrumentation.targetContext.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .forEach { instrumentation.uiAutomation.grantRuntimePermission(pkg, it) }
    }

    @Test
    fun wrongPopIsRejectedAndSensorAdvertisesAgain(): Unit = runBlocking {
        val client = SensorClient(connectSensor(name, 30.seconds))
        assertFailsWith<SensorCodeRefusedException> { client.startSession(if (pop == "00000000") "11111111" else "00000000") }
        delay(2_000)
        // The client closed the link after the failure, so the sensor must be connectable again.
        val again = SensorClient(connectSensor(name, 30.seconds))
        again.startSession(pop)
        again.close()
    }

    /**
     * The settings wizard path (steps 2-4) on a real board: session, model write, Wi-Fi setup with status
     * polling, then a reconnect after the sensor restarted its BLE service. Needs `wifiSsidB64` and
     * `wifiPasswordB64`; use the network the board already uses, because the sensor joins it.
     */
    @Test
    fun wizardSetupFlow(): Unit = runBlocking {
        assumeTrue("wifiSsidB64 and wifiPasswordB64 runner arguments not set", wifiSsid != null && wifiPassword != null)
        val label = SensorLabel(name, pop)
        val setup = SensorSetupSession()
        try {
            setup.connect(label)
            assertTrue(setup.writeModel(label, "TEST-MODEL-02"))
            setup.provisionWifi(label, wifiSsid!!, wifiPassword!!)
            println("SENSOR wifi provisioned")
            // provisionWifi closed the link; the sensor restarts BLE and the next request reconnects.
            delay(2_000)
            assertTrue(setup.writeModel(label, "TEST-MODEL-01"))
            println("SENSOR model rewritten after reconnect")
        } finally {
            setup.close()
        }
        val client = SensorClient(connectSensor(name, 30.seconds))
        try {
            client.startSession(pop)
            assertEquals("TEST-MODEL-01", client.readModel())
            assertTrue(client.diagnostics().has(SensorDiag.WIFI_PROVISIONED))
        } finally {
            client.close()
        }
    }

    @Test
    fun sessionModelAndDiagnostics(): Unit = runBlocking {
        val client = SensorClient(connectSensor(name, 30.seconds))
        try {
            val version = client.protocolVersion()
            println("SENSOR proto-ver $version")
            assertTrue("senplo-cmd-v1" in version && "senplo-model-v1" in version, version)
            client.startSession(pop)
            println("SENSOR model ${client.readModel()}")
            val diag = client.diagnostics()
            println("SENSOR diag $diag")
            assertEquals(1, diag.version)
        } finally {
            client.close()
        }
    }
}

private fun decodeBase64(value: String): String = String(Base64.decode(value, Base64.DEFAULT), Charsets.UTF_8)

package com.senplo.plocare.sensor

import com.russhwolf.settings.ExperimentalSettingsApi
import com.russhwolf.settings.ExperimentalSettingsImplementation
import com.russhwolf.settings.KeychainSettings
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.CFBridgingRetain
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrService

/** A Keychain item of this device only: it is in no iCloud sync and in no backup for another device. */
@OptIn(ExperimentalSettingsApi::class, ExperimentalSettingsImplementation::class, ExperimentalForeignApi::class)
internal class KeychainSecretStorage : SecretStorage {
    private val keychain = KeychainSettings(
        kSecAttrService to CFBridgingRetain("plocare.sensorcodes"),
        kSecAttrAccessible to kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
    )

    override fun read(): String? = keychain.getStringOrNull(VALUE)

    override fun write(value: String) = keychain.putString(VALUE, value)

    override fun delete() = keychain.remove(VALUE)

    private companion object {
        const val VALUE = "value"
    }
}

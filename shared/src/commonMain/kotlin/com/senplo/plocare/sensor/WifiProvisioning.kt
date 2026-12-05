package com.senplo.plocare.sensor

/**
 * Espressif `network_provisioning` messages for `prov-config` (`NetworkConfigPayload`) and `prov-ctrl`
 * (`NetworkCtrlPayload`). Field numbers follow `network_config.proto` and `network_ctrl.proto`.
 */
internal object WifiMessages {
    private const val TYPE_CMD_GET_STATUS = 0L
    private const val TYPE_CMD_SET_CONFIG = 2L
    private const val TYPE_CMD_APPLY_CONFIG = 4L
    private const val TYPE_CMD_CTRL_RESET = 1L

    fun getStatus(): ByteArray = ProtoWriter().varint(1, TYPE_CMD_GET_STATUS).message(10) {}.toByteArray()

    fun setConfig(ssid: String, passphrase: String): ByteArray = ProtoWriter()
        .varint(1, TYPE_CMD_SET_CONFIG)
        .message(12) {
            bytes(1, ssid.encodeToByteArray())
            bytes(2, passphrase.encodeToByteArray())
        }
        .toByteArray()

    fun applyConfig(): ByteArray = ProtoWriter().varint(1, TYPE_CMD_APPLY_CONFIG).message(14) {}.toByteArray()

    fun ctrlReset(): ByteArray = ProtoWriter().varint(1, TYPE_CMD_CTRL_RESET).message(11) {}.toByteArray()

    /** Status of `RespSetWifiConfig` (field 13) or `RespApplyWifiConfig` (field 15); 0 is success. */
    fun responseStatus(response: ByteArray, field: Int): Int =
        ProtoMessage(response).message(field)?.int(1) ?: throw SensorProtocolException("prov-config response $field missing")

    fun ctrlStatus(response: ByteArray): Int = ProtoMessage(response).int(2)

    fun parseStatus(response: ByteArray): WifiStatus {
        val resp = ProtoMessage(response).message(11) ?: throw SensorProtocolException("RespGetWifiStatus missing")
        if (resp.int(1) != 0) throw SensorException("prov-config status ${resp.int(1)}")
        return when (resp.int(2)) {
            0 -> WifiStatus.Connected
            1 -> WifiStatus.Connecting
            2 -> WifiStatus.Disconnected
            3 -> WifiStatus.Failed(
                when {
                    !resp.has(10) -> WifiFailure.OTHER
                    resp.int(10) == 0 -> WifiFailure.AUTH
                    resp.int(10) == 1 -> WifiFailure.NOT_FOUND
                    else -> WifiFailure.OTHER
                },
            )
            else -> throw SensorProtocolException("Unknown Wi-Fi state ${resp.int(2)}")
        }
    }
}

internal sealed interface WifiStatus {
    data object Connected : WifiStatus
    data object Connecting : WifiStatus
    data object Disconnected : WifiStatus
    data class Failed(val reason: WifiFailure) : WifiStatus
}

enum class WifiFailure { AUTH, NOT_FOUND, TIMEOUT, OTHER }

/** Wi-Fi setup failed on the sensor side; the sensor was reset for another attempt in the same session. */
class WifiSetupException(val reason: WifiFailure) : SensorException("Wi-Fi setup failed: $reason")

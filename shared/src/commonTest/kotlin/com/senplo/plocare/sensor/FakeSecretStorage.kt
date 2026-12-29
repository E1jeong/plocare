package com.senplo.plocare.sensor

/** The platform's storage without encryption. */
internal class FakeSecretStorage(var value: String? = null) : SecretStorage {
    var broken = false
    var refusesWrites = false

    override fun read(): String? = if (broken) error("no key") else value

    override fun write(value: String) {
        if (broken || refusesWrites) error("no key")
        this.value = value
    }

    override fun delete() {
        value = null
        broken = false
    }
}

package it.micheledg.materialious.app.profiles

class MemoryStorage(var text: String? = null) : RegistryStorage {
    override fun read() = text
    override fun write(text: String) { this.text = text }
}

class MemorySecrets : SecretStore {
    val map = HashMap<String, String>()
    override fun put(profileId: String, value: String) { map[profileId] = value }
    override fun get(profileId: String) = map[profileId]
    override fun delete(profileId: String) { map.remove(profileId) }
}

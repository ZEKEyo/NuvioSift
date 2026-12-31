package com.nuvio.tv.core.sync

import com.nuvio.tv.data.remote.supabase.SupabaseProviderCredential
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

internal object ProviderCredentialIds {
    const val MDBLIST = "mdblist"
    const val ANIMESKIP = "animeskip"
    const val TMDB = "tmdb"

    fun debrid(providerId: String): String = "debrid:$providerId"
}

internal data class ProviderCredentialValue(
    val provider: String,
    val field: String,
    val value: String
) {
    fun credentialJson() = buildJsonObject {
        put(field, value.trim())
    }
}

internal data class ProviderCredentialSnapshot(
    val profileId: Int,
    val values: List<ProviderCredentialValue>
) {
    init {
        require(values.map(ProviderCredentialValue::provider).distinct().size == values.size)
    }

    fun valueOf(provider: String): String = values.firstOrNull { it.provider == provider }?.value.orEmpty()

    fun with(provider: String, value: String): ProviderCredentialSnapshot =
        copy(values = values.map { if (it.provider == provider) it.copy(value = value) else it })

    fun mergeRemote(rows: List<SupabaseProviderCredential>): ProviderCredentialSnapshot {
        val remoteByProvider = rows.associateBy { it.provider.lowercase() }
        return copy(
            values = values.map { local ->
                val remote = remoteByProvider[local.provider] ?: return@map local
                val element = remote.credentialJson[local.field] as? JsonPrimitive
                    ?: error("Invalid credential payload for ${local.provider}")
                val value = element.contentOrNull
                    ?: error("Invalid credential value for ${local.provider}")
                local.copy(value = value.trim())
            }
        )
    }
}

internal fun shouldSeedProviderCredentials(
    snapshot: ProviderCredentialSnapshot,
    rows: List<SupabaseProviderCredential>
): Boolean {
    val remoteProviders = rows.mapTo(mutableSetOf()) { row -> row.provider.lowercase() }
    return snapshot.values.any { credential -> credential.provider.lowercase() !in remoteProviders }
}

/** The keys of [source] on top of those of [target]; a blank source key never clears one the target has. */
internal fun mergeCredentialRows(
    source: List<SupabaseProviderCredential>,
    target: List<SupabaseProviderCredential>
): List<SupabaseProviderCredential> {
    val filled = source.filter { row -> row.credentialJson.values.any { (it as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true } }
    val taken = filled.mapTo(mutableSetOf()) { it.provider.lowercase() }
    return filled + target.filter { it.provider.lowercase() !in taken }
}

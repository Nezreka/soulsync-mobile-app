package net.ssync.app.player

import net.ssync.connect.CandidateAddress
import net.ssync.network.PublicUrlVerifier
import net.ssync.network.candidateList
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.storage.PairedServerRecord

/**
 * the server's addresses as it says them now: home, tailscale, its public one.
 * the public one (a tunnel) only joins after it proved, with the key pinned at
 * pairing, that it leads to this server. null when the server couldn't be asked.
 * kept out of PlayerShell's composable on purpose (the shield's verifier).
 */
internal suspend fun refreshCandidates(api: PlayerApiClient, record: PairedServerRecord): List<CandidateAddress>? {
    val reach = (api.fetchDeviceReach() as? MusicApiResult.Success)?.data ?: return null
    if (reach.addresses.isEmpty() && reach.publicUrl == null) return null
    val proved = reach.publicUrl?.takeIf { PublicUrlVerifier.verify(it, record.serverPubkey) }
    return candidateList(reach.addresses, proved)
}

/**
 * after a restart nothing is trusted yet, so a saved public address (and a last
 * working one that is it) proves itself again before anything uses it. a host
 * already proved this run is skipped.
 */
internal suspend fun reproveSavedPublic(record: PairedServerRecord) {
    val saved = record.candidateAddresses.filter { it.scope == net.ssync.connect.CandidateScope.CUSTOM }.map { it.url } +
        listOf(record.lastWorkingBaseUrl)
    for (url in saved.distinct()) {
        val host = net.ssync.connect.PublicUrlCheck.host(url) ?: continue
        if (net.ssync.connect.ConnectLabelDns.decode(host) != null) continue // a connect name: the pin covers it
        if (net.ssync.network.TrustedPublicHosts.contains(host)) continue
        PublicUrlVerifier.verify(url, record.serverPubkey)
    }
}

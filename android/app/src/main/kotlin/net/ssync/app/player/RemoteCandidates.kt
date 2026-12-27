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

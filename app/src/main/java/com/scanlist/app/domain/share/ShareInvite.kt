package com.scanlist.app.domain.share

import java.security.SecureRandom

/**
 * Ce que porte le QR code d'un partage (decision 45) : de quoi relier les deux
 * telephones, et rien du dossier lui-meme. Le nom ne sert qu'a l'afficher tout de suite
 * sur le telephone qui recoit ; le dossier passe ensuite par la liaison.
 *
 * Le jeton est tire au hasard pour ce seul partage : le telephone qui envoie n'accepte
 * que celui qui le presente, c'est-a-dire celui qui a lu le code sur son ecran.
 */
data class ShareInvite(
    val token: String,
    val kind: Kind,
    val name: String,
) {
    enum class Kind(val code: Char) {
        FOLDER('D'),
        COMPARISON('C'),
    }
}

object ShareInvites {

    /** Version du partage : deux telephones qui n'ont pas la meme ne se relient pas. */
    const val VERSION = 1

    private const val PREFIX = "SUIVIEMAT"
    private const val SEPARATOR = ';'
    private const val TOKEN_LENGTH = 12

    /** Sans 0, O, 1, I ni L : un jeton se lit parfois a voix haute en cas de souci. */
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    sealed interface Read {
        data class Ok(val invite: ShareInvite) : Read

        /** Un partage SuivieMAT d'une autre version : les deux telephones sont a mettre a jour. */
        data class OtherVersion(val version: Int) : Read

        /** Tout autre code : une etiquette, un lien... Il ne fait rien (decision 7). */
        data object NotAnInvite : Read
    }

    fun encode(invite: ShareInvite): String =
        listOf(PREFIX, VERSION.toString(), invite.token, invite.kind.code.toString(), invite.name)
            .joinToString(SEPARATOR.toString())

    fun read(text: String): Read {
        // Le nom vient en dernier : il peut lui-meme contenir le separateur.
        val parts = text.split(SEPARATOR, limit = 5)
        if (parts.size < 2 || parts[0] != PREFIX) return Read.NotAnInvite
        val version = parts[1].toIntOrNull() ?: return Read.NotAnInvite
        if (version != VERSION) return Read.OtherVersion(version)
        if (parts.size != 5) return Read.NotAnInvite
        val token = parts[2]
        if (token.length != TOKEN_LENGTH || token.any { it !in ALPHABET }) return Read.NotAnInvite
        val kind = ShareInvite.Kind.entries.firstOrNull { it.code.toString() == parts[3] }
            ?: return Read.NotAnInvite
        return Read.Ok(ShareInvite(token, kind, parts[4]))
    }

    fun newToken(random: java.util.Random = SecureRandom()): String =
        String(CharArray(TOKEN_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
}

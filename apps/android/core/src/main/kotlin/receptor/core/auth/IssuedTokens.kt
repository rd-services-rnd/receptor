package receptor.core.auth

internal class IssuedTokens(val reply: AuthReply, val accessHash: String, val refreshHash: String, val tokens: RefreshReplay.Reply)

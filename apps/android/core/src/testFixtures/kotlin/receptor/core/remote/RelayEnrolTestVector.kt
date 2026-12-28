package receptor.core.remote

object RelayEnrolTestVector {
    const val CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
    const val GRANT = "user_owner1.cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
    const val ACCOUNT = "owner@example.com"
    const val STATEMENT = "receptor-relay-v1\nenrol\n$CHALLENGE\n$GRANT\n$ACCOUNT"
}

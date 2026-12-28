package receptor.core.remote

object RelayNarrowTestVector {
    const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBK3GWdv/fbVlOhhPMkYbFDiGXmAn3LY5YfxHIvOCQIvVlaCzbq0FmUy3/p+ApwE8lBjuiOYFd2PWCcdVX1/okw=="
    const val STATEMENT = "receptor-relay-v1\nnarrow\n0123456789ab\n42\nrevoke\nabcd2345"
    const val SIGNATURE = "luY22Fvufw2ducDx-5g-d9P-EjBZMY64edr0ldY5b6dzLcqSgw0eOSz1drytQj34tWjURElojaSN3cW4KPYU8A"
    const val SEQ = 42L
    val PHONE = RelayPhoneId.parse("0123456789ab")
    val NARROWING = RemoteNarrowing.RevokeConnection(ConnectionRef.parse("abcd2345"))
}

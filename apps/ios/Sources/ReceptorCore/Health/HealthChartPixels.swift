public enum HealthChartPixels {
    public static let bytesPerPixel = 4
    static let fewestSeriesPixels = 24
    private static let greenLead = 40

    public static func hasSeries(_ rgba: some Sequence<UInt8>) -> Bool {
        var pixel: (red: Int, green: Int) = (0, 0)
        var channel = 0
        var found = 0
        for byte in rgba {
            switch channel {
            case 0: pixel.red = Int(byte)
            case 1: pixel.green = Int(byte)
            case 2 where pixel.green > pixel.red + greenLead && pixel.green > Int(byte) + greenLead: found += 1
            default: break
            }
            guard found < fewestSeriesPixels else {
                return true
            }
            channel = (channel + 1) % bytesPerPixel
        }
        return false
    }
}

package receptor.core.doctor

import kotlin.test.Test
import kotlin.test.assertEquals

class VendorTest {
    @Test fun detectsVendorsFromManufacturerOrBrand() {
        assertEquals(Vendor.SAMSUNG, Vendor.toVendor("samsung", "samsung"))
        assertEquals(Vendor.XIAOMI, Vendor.toVendor("Xiaomi", "Redmi"))
        assertEquals(Vendor.XIAOMI, Vendor.toVendor("unknown", "POCO"))
        assertEquals(Vendor.OPPO, Vendor.toVendor("OPPO", "OPPO"))
        assertEquals(Vendor.REALME, Vendor.toVendor("realme", "realme"))
        assertEquals(Vendor.ONEPLUS, Vendor.toVendor("OnePlus", "OnePlus"))
        assertEquals(Vendor.VIVO, Vendor.toVendor("vivo", "iQOO"))
        assertEquals(Vendor.HUAWEI, Vendor.toVendor("HUAWEI", "HUAWEI"))
        assertEquals(Vendor.HONOR, Vendor.toVendor("HONOR", "HONOR"))
        assertEquals(Vendor.GOOGLE, Vendor.toVendor("Google", "google"))
    }

    @Test fun anUnknownMakerIsOther() {
        assertEquals(Vendor.OTHER, Vendor.toVendor("Fairphone", "Fairphone"))
    }

    @Test fun phonesWithoutAnAutostartSwitchAreNotLimited() {
        assertEquals(listOf(Vendor.SAMSUNG, Vendor.GOOGLE), Vendor.entries.filter { it.autostart is Vendor.Autostart.NotLimited })
    }
}

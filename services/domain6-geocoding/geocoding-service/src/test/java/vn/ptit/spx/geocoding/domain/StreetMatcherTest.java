package vn.ptit.spx.geocoding.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StreetMatcherTest {

    @Test
    void extractsStreetName_withoutHouseNumberAndAccents() {
        assertEquals("man thien", StreetMatcher.streetOf("97 Man Thiện"));
        assertEquals("cong xa paris", StreetMatcher.streetOf("01 Công xã Paris"));
        assertEquals("le loi", StreetMatcher.streetOf("Số 120 Đường Lê Lợi, Phường Bến Thành"));
        assertEquals("vo van ngan", StreetMatcher.streetOf("88A Võ Văn Ngân"));
        assertNull(StreetMatcher.streetOf("Hẻm 12/3 Lê Lợi"), "có số trong tên -> không kiểm tra");
        assertNull(StreetMatcher.streetOf("12"));
    }

    @Test
    void houseNumber_isMatchedAsWholeToken() {
        assertEquals("135", StreetMatcher.houseNumberOf("135 Nam Kỳ Khởi Nghĩa"));
        assertEquals("1", StreetMatcher.houseNumberOf("01 Công xã Paris"));
        assertEquals("88a", StreetMatcher.houseNumberOf("Số 88A Võ Văn Ngân"));
        assertNull(StreetMatcher.houseNumberOf("Hẻm 12/3 Lê Lợi"));
        assertTrue(StreetMatcher.mentionsHouseNumber("Dinh Độc Lập, 135, Nam Kỳ Khởi Nghĩa", "135"));
        assertTrue(StreetMatcher.mentionsHouseNumber("Nhà thờ, 1, Công xã Paris", "1"));
        assertFalse(StreetMatcher.mentionsHouseNumber("Nam Kỳ Khởi Nghĩa, 71316", "135"));
        assertFalse(StreetMatcher.mentionsHouseNumber("bất kỳ", null));
    }

    @Test
    void mentions_comparesWholeWords_ignoringAccents() {
        assertTrue(StreetMatcher.mentions("Học viện Bưu chính, 97, Man Thiện, Phường Tăng Nhơn Phú", "man thien"));
        assertFalse(StreetMatcher.mentions("Trường Chinh, Phường Tân Sơn Nhì", "truong son"));
        assertFalse(StreetMatcher.mentions("Đường Lê Lợi Mới", "le loi moi xyz"));
        assertTrue(StreetMatcher.mentions("bất kỳ", null), "không tách được tên đường -> không chặn");
    }
}

package vn.ptit.spx.orderservice.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackingCodeGeneratorTest {

    @Test
    void suffixUsesOnlyUnambiguousAlphabetAndFixedLength() {
        for (int i = 0; i < 1000; i++) {
            String suffix = OrderService.randomTrackingSuffix();
            assertEquals(OrderService.TRACKING_RANDOM_LENGTH, suffix.length());
            assertTrue(suffix.matches("[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{8}"), suffix);
        }
    }

    @Test
    void suffixesDoNotRepeatInPractice() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            seen.add(OrderService.randomTrackingSuffix());
        }
        assertEquals(10_000, seen.size());
    }
}

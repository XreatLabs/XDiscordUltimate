package com.xreatlabs.xdiscordultimate.modules.stats;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeeklyWinnersTest {

    @Test
    void highestGainFirstAndNobodyWithoutGain() {
        List<String> names = PlayerStatsModule.winners(Map.of("A", 5L, "B", 9L, "C", 0L, "D", 5L, "E", 1L), 3)
            .stream().map(Map.Entry::getKey).collect(Collectors.toList());
        assertEquals(List.of("B", "A", "D"), names);
        assertEquals(1, PlayerStatsModule.winners(Map.of("A", 5L, "B", -2L), 3).size());
    }
}

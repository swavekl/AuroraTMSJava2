package com.auroratms.justgo;

import com.auroratms.AbstractServiceTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

@TestPropertySource(properties = "spring.quartz.auto-startup=false")
public class DailyUpdateRatingsJobTest extends AbstractServiceTest {

    @Autowired
    private UsattRatingsUpdateService usattRatingsUpdateService;

    @Test
    public void testDownloadAllPlayersFromUsatt() throws Exception {
        long startTime = System.currentTimeMillis();
        String reportFilename = usattRatingsUpdateService.downloadAllPlayerRecords(new com.auroratms.ratingsprocessing.RatingsProcessorStatus());
        long elapsedMillis = System.currentTimeMillis() - startTime;

        long rowCount;
        try (Stream<String> lines = Files.lines(Path.of(reportFilename))) {
            rowCount = Math.max(0, lines.count() - 1); // exclude CSV header
        }

        assertTrue(Files.exists(Path.of(reportFilename)), "Ratings export file should exist");
        assertTrue(rowCount > 0, "Ratings export should contain player records");
        System.out.printf("Downloaded %d USATT player records in %.2f seconds (%s)%n",
                rowCount, elapsedMillis / 1000.0, reportFilename);
    }
}

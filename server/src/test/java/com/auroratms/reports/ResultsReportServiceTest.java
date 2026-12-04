package com.auroratms.reports;

import com.auroratms.AbstractServiceTest;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.match.Match;
import com.auroratms.match.MatchCard;
import com.auroratms.match.MatchCardService;
import com.auroratms.match.MatchService;
import com.auroratms.profile.UserProfileExt;
import com.auroratms.profile.UserProfileExtService;
import com.auroratms.tournamententry.TournamentEntry;
import com.auroratms.tournamententry.TournamentEntryService;
import com.auroratms.usatt.UsattDataService;
import com.auroratms.usatt.UsattPlayerRecord;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.junit.jupiter.api.Assertions.*;

@Transactional
public class ResultsReportServiceTest extends AbstractServiceTest {

    @Autowired
    private ResultsReportService resultsReportService;

    @Test
    public void testReportGeneration() throws IOException {
        String reportFilename = resultsReportService.generateReport(153);
        File reportFile = new File(reportFilename);
        assertTrue(reportFile.exists(),"report file not created");

        long length = reportFile.length();
        assertTrue(length > 100, "wrong length of report file");

        try (FileInputStream inputStream = new FileInputStream(reportFile);
             Workbook workbook = WorkbookFactory.create(inputStream)) {
            assertEquals(3, workbook.getNumberOfSheets());
            assertEquals("Singles Results", workbook.getSheetName(0));
            assertEquals("Doubles Results", workbook.getSheetName(1));
            assertEquals("Estimated Ratings", workbook.getSheetName(2));

            DataFormatter formatter = new DataFormatter();
            Sheet singlesSheet = workbook.getSheet("Singles Results");
            assertHeaders(singlesSheet, formatter, "Rating Type", "Winner Name", "Winner Membership#",
                    "Loser Name", "Loser Membership#", "Scores", "Event");
            for (int rowNum = 1; rowNum <= singlesSheet.getLastRowNum(); rowNum++) {
                Row row = singlesSheet.getRow(rowNum);
                if (row == null || isBlank(formatter.formatCellValue(row.getCell(0)))) {
                    continue;
                }
                String ratingType = formatter.formatCellValue(row.getCell(0));
                assertNonBlankCells(row, formatter, 0, 1, 2, 3, 4, 5, 6);
                assertTrue(Set.of("Singles", "Hardbat", "Sandpaper").contains(ratingType),
                        "unexpected rating type: " + ratingType);
            }

            Sheet doublesSheet = workbook.getSheet("Doubles Results");
            assertHeaders(doublesSheet, formatter, "Winner1 Name", "Winner1 Membership#", "Winner2 Name",
                    "Winner2 Membership#", "Loser1 Name", "Loser1 Membership#", "Loser2 Name",
                    "Loser2 Membership#", "Scores", "Event");

            Sheet ratingsSheet = workbook.getSheet("Estimated Ratings");
            assertHeaders(ratingsSheet, formatter, "Name", "Membership#", "Est Rating");
        }
    }

    @Test
    public void testReportRowsForSinglesDoublesHardbatAndSandpaper() throws IOException {
        TournamentEventEntityService eventService = mock(TournamentEventEntityService.class);
        MatchCardService matchCardService = mock(MatchCardService.class);
        MatchService matchService = mock(MatchService.class);
        UserProfileExtService profileService = mock(UserProfileExtService.class);
        UsattDataService usattService = mock(UsattDataService.class);
        TournamentEntryService entryService = mock(TournamentEntryService.class);

        ResultsReportService service = new ResultsReportService();
        ReflectionTestUtils.setField(service, "tournamentEventEntityService", eventService);
        ReflectionTestUtils.setField(service, "matchCardService", matchCardService);
        ReflectionTestUtils.setField(service, "matchService", matchService);
        ReflectionTestUtils.setField(service, "userProfileExtService", profileService);
        ReflectionTestUtils.setField(service, "usattDataService", usattService);
        ReflectionTestUtils.setField(service, "tournamentEntryService", entryService);

        List<String[]> singlesFixtureRows = readTsv("matchresutlsdata/SinglesMatches.tsv");
        List<String[]> doublesFixtureRows = readTsv("matchresutlsdata/DoublesMatches.tsv");
        Map<String, String> membershipIdToName = new LinkedHashMap<>();
        singlesFixtureRows.forEach(row -> {
            membershipIdToName.put(row[2], row[1]);
            membershipIdToName.put(row[4], row[3]);
        });
        doublesFixtureRows.forEach(row -> {
            membershipIdToName.put(row[1], row[0]);
            membershipIdToName.put(row[3], row[2]);
            membershipIdToName.put(row[5], row[4]);
            membershipIdToName.put(row[7], row[6]);
        });
        Map<String, Integer> estimatedRatings = Map.of(
                "1200076", 1800,
                "1201729", 1300,
                "1200216", 750,
                "1195104", 1650,
                "1201681", 200,
                "285400", 1100);

        List<TournamentEntry> entries = new ArrayList<>();
        Map<String, UserProfileExt> profiles = new LinkedHashMap<>();
        List<UsattPlayerRecord> playerRecords = new ArrayList<>();
        membershipIdToName.forEach((membershipIdString, fullName) -> {
            long membershipId = Long.parseLong(membershipIdString);
            String profileId = "fixture-" + membershipIdString;
            TournamentEntry entry = new TournamentEntry();
            entry.setProfileId(profileId);
            entry.setSeedRating(estimatedRatings.getOrDefault(membershipIdString, 0));
            entries.add(entry);

            UserProfileExt profile = new UserProfileExt();
            profile.setProfileId(profileId);
            profile.setMembershipId(membershipId);
            profiles.put(profileId, profile);

            UsattPlayerRecord record = new UsattPlayerRecord();
            record.setMembershipId(membershipId);
            int lastSpace = fullName.lastIndexOf(' ');
            record.setFirstName(lastSpace > 0 ? fullName.substring(0, lastSpace) : fullName);
            record.setLastName(lastSpace > 0 ? fullName.substring(lastSpace + 1) : "");
            record.setLastTournamentPlayedDate(estimatedRatings.containsKey(membershipIdString) ? null : new Date());
            playerRecords.add(record);
        });

        Map<String, List<String[]>> singlesByEvent = groupByEvent(singlesFixtureRows, 6);
        Map<String, List<String[]>> doublesByEvent = groupByEvent(doublesFixtureRows, 9);
        List<TournamentEvent> events = new ArrayList<>();
        long[] nextEventId = {1};
        long[] nextCardId = {1};
        singlesByEvent.forEach((eventName, rows) -> events.add(makeFixtureEvent(eventName, false, rows,
                profiles, matchCardService, matchService, nextEventId[0]++, nextCardId)));
        doublesByEvent.forEach((eventName, rows) -> events.add(makeFixtureEvent(eventName, true, rows,
                profiles, matchCardService, matchService, nextEventId[0]++, nextCardId)));

        when(eventService.list(anyLong(), any())).thenReturn(events);
        when(entryService.listForTournament(anyLong())).thenReturn(entries);
        when(profileService.findByProfileIds(anyList())).thenReturn(profiles);
        when(usattService.findAllByMembershipIdIn(anyList())).thenReturn(playerRecords);

        String reportFilename = service.generateReport(System.currentTimeMillis());
        File reportFile = new File(reportFilename);
        assertTrue(reportFile.exists(), "synthetic report file not created");
        try (FileInputStream inputStream = new FileInputStream(reportFile);
             Workbook workbook = WorkbookFactory.create(inputStream)) {
            DataFormatter formatter = new DataFormatter();
            Sheet singlesSheet = workbook.getSheet("Singles Results");
            assertEquals(singlesFixtureRows.size() + 1, singlesSheet.getPhysicalNumberOfRows());
            assertEquals(Set.of("Singles", "Hardbat", "Sandpaper"), getValues(singlesSheet, 0, formatter));
            Set<String> roundsFound = getValues(singlesSheet, 6, formatter);
            assertTrue(roundsFound.stream().anyMatch(value -> value.contains("Round Robin")));
            assertTrue(roundsFound.stream().anyMatch(value -> value.contains("Quarter-Final")));
            assertTrue(roundsFound.stream().anyMatch(value -> value.contains("Semi-Final")));
            assertTrue(roundsFound.stream().anyMatch(value -> value.endsWith(" - Final")));
            for (int rowNum = 1; rowNum <= singlesSheet.getLastRowNum(); rowNum++) {
                assertNonBlankCells(singlesSheet.getRow(rowNum), formatter, 0, 1, 2, 3, 4, 5, 6);
            }
            assertFixtureEventNames(singlesFixtureRows, 0, 6, singlesSheet, formatter);

            Sheet doublesSheet = workbook.getSheet("Doubles Results");
            assertEquals(doublesFixtureRows.size() + 1, doublesSheet.getPhysicalNumberOfRows());
            assertNonBlankCells(doublesSheet.getRow(1), formatter, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
            Set<String> doublesRoundsFound = getValues(doublesSheet, 9, formatter);
            assertTrue(doublesRoundsFound.stream().anyMatch(value -> value.contains("Quarter-Final")));
            assertTrue(doublesRoundsFound.stream().anyMatch(value -> value.contains("Semi-Final")));
            assertTrue(doublesRoundsFound.stream().anyMatch(value -> value.endsWith(" - Final")));
            assertFixtureEventNames(doublesFixtureRows, -1, 9, doublesSheet, formatter);

            Sheet ratingsSheet = workbook.getSheet("Estimated Ratings");
            assertEquals(estimatedRatings.size() + 1, ratingsSheet.getPhysicalNumberOfRows());
            Map<String, String> actualEstimatedRatings = new LinkedHashMap<>();
            for (int rowNum = 1; rowNum <= ratingsSheet.getLastRowNum(); rowNum++) {
                Row row = ratingsSheet.getRow(rowNum);
                actualEstimatedRatings.put(formatter.formatCellValue(row.getCell(1)),
                        formatter.formatCellValue(row.getCell(0)) + "\t" + formatter.formatCellValue(row.getCell(2)));
            }
            assertEquals(Map.of(
                    "1200076", "Haibin Jiang\t1800",
                    "1201729", "Tam Nguyen\t1300",
                    "1200216", "Karthik Roshan Raja Rajeshwaran\t750",
                    "1195104", "Juan Saavedra\t1650",
                    "1201681", "Elisa Varghese\t200",
                    "285400", "Alan Wen\t1100"), actualEstimatedRatings);
        }
    }

    @Test
    public void testHardbatBestOfThreeCompactScoreUsesTwentyOnePoints() {
        Match match = new Match();
        match.setPlayerAProfileId("winner");
        match.setPlayerBProfileId("loser");
        match.setGame1ScoreSideA((byte) 21);
        match.setGame1ScoreSideB((byte) 18);
        match.setGame2ScoreSideA((byte) 8);
        match.setGame2ScoreSideB((byte) 21);
        match.setGame3ScoreSideA((byte) 22);
        match.setGame3ScoreSideB((byte) 20);

        assertTrue(match.isMatchFinished(3, 21));
        assertEquals("18,-8,20", match.getCompactResult(3, 21));
    }

    private TournamentEvent makeEvent(long id, String name, boolean doubles) {
        TournamentEvent event = new TournamentEvent();
        event.setId(id);
        event.setName(name);
        event.setDoubles(doubles);
        String normalizedName = name.toLowerCase(java.util.Locale.ROOT);
        event.setPointsPerGame(normalizedName.contains("hardbat") || normalizedName.contains("sandpaper") ? 21 : 11);
        event.setNumberOfGames(3);
        return event;
    }

    private List<String[]> readTsv(String resourceName) throws IOException {
        InputStream stream = getClass().getClassLoader().getResourceAsStream(resourceName);
        assertNotNull(stream, "missing test fixture " + resourceName);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return reader.lines().skip(1).filter(line -> !line.isBlank())
                    .map(line -> line.split("\\t", -1)).toList();
        }
    }

    private Map<String, List<String[]>> groupByEvent(List<String[]> fixtureRows, int eventColumn) {
        Map<String, List<String[]>> rowsByEvent = new LinkedHashMap<>();
        fixtureRows.forEach(row -> rowsByEvent.computeIfAbsent(row[eventColumn], name -> new ArrayList<>()).add(row));
        return rowsByEvent;
    }

    private TournamentEvent makeFixtureEvent(String eventName,
                                             boolean doubles,
                                             List<String[]> rows,
                                             Map<String, UserProfileExt> profiles,
                                             MatchCardService matchCardService,
                                             MatchService matchService,
                                             long eventId,
                                             long[] nextCardId) {
        TournamentEvent event = makeEvent(eventId, eventName, doubles);
        List<MatchCard> cards = new ArrayList<>();
        List<Match> matches = new ArrayList<>();
        for (String[] row : rows) {
            MatchCard card = new MatchCard();
            card.setId(nextCardId[0]++);
            card.setEventFk(eventId);
            card.setNumberOfGames(3);
            card.setRound(getRoundNumber(eventName));
            if (card.getRound() == 2) {
                card.setGroupNum(1);
            }
            cards.add(card);

            String sideA;
            String sideB;
            String scores;
            if (doubles) {
                sideA = profileId(row[1]) + ";" + profileId(row[3]);
                sideB = profileId(row[5]) + ";" + profileId(row[7]);
                scores = row[8];
            } else {
                sideA = profileId(row[2]);
                sideB = profileId(row[4]);
                scores = row[5];
            }

            Match match = mock(Match.class);
            when(match.getMatchCard()).thenReturn(card);
            when(match.getPlayerAProfileId()).thenReturn(sideA);
            when(match.getPlayerBProfileId()).thenReturn(sideB);
            when(match.isMatchFinished(3, event.getPointsPerGame())).thenReturn(true);
            when(match.isSideADefaulted()).thenReturn(false);
            when(match.isSideBDefaulted()).thenReturn(false);
            when(match.isMatchWinner(sideA, 3, event.getPointsPerGame())).thenReturn(true);
            when(match.getCompactResult(3, event.getPointsPerGame())).thenReturn(scores);
            matches.add(match);
        }
        when(matchCardService.findAllConfiguredForEvent(eventId)).thenReturn(cards);
        when(matchService.findAllByMatchCardIn(cards)).thenReturn(matches);
        return event;
    }

    private int getRoundNumber(String eventName) {
        if (eventName.contains("Quarters")) {
            return 8;
        }
        if (eventName.contains("Semis")) {
            return 4;
        }
        if (eventName.contains("Finals")) {
            return 2;
        }
        if (eventName.contains("Prelims")) {
            return 64;
        }
        return 0;
    }

    private String profileId(String membershipId) {
        return "fixture-" + membershipId;
    }

    private Set<String> getValues(Sheet sheet, int column, DataFormatter formatter) {
        Set<String> values = new HashSet<>();
        for (int rowNum = 1; rowNum <= sheet.getLastRowNum(); rowNum++) {
            Row row = sheet.getRow(rowNum);
            if (row != null) {
                values.add(formatter.formatCellValue(row.getCell(column)));
            }
        }
        return values;
    }

    private void assertFixtureEventNames(List<String[]> fixtureRows,
                                         int ratingTypeColumn,
                                         int eventNameColumn,
                                         Sheet sheet,
                                         DataFormatter formatter) {
        Set<String> eventNames = new HashSet<>();
        Map<String, Set<String>> expectedRatingTypesByEvent = new LinkedHashMap<>();
        for (String[] fixtureRow : fixtureRows) {
            String eventName = fixtureRow[eventNameColumn];
            eventNames.add(eventName);
            if (ratingTypeColumn >= 0) {
                expectedRatingTypesByEvent.computeIfAbsent(eventName, name -> new HashSet<>())
                        .add(fixtureRow[ratingTypeColumn]);
            }
        }

        for (String eventName : eventNames) {
            Set<String> actualRatingTypes = new HashSet<>();
            boolean eventWasReported = false;
            for (int rowNum = 1; rowNum <= sheet.getLastRowNum(); rowNum++) {
                Row row = sheet.getRow(rowNum);
                String reportedEvent = formatter.formatCellValue(row.getCell(sheet.getSheetName().equals("Singles Results") ? 6 : 9));
                if (reportedEvent.startsWith(eventName + " - ")) {
                    eventWasReported = true;
                    if (ratingTypeColumn >= 0) {
                        actualRatingTypes.add(formatter.formatCellValue(row.getCell(0)));
                    }
                }
            }
            assertTrue(eventWasReported, "event name was not represented in report: " + eventName);
            if (ratingTypeColumn >= 0) {
                assertEquals(expectedRatingTypesByEvent.get(eventName), actualRatingTypes,
                        "wrong report type for event " + eventName);
            }
        }
    }

    private void assertHeaders(Sheet sheet, DataFormatter formatter, String... expectedHeaders) {
        Row headerRow = sheet.getRow(0);
        assertNotNull(headerRow, "missing header row in " + sheet.getSheetName());
        for (int column = 0; column < expectedHeaders.length; column++) {
            assertEquals(expectedHeaders[column], formatter.formatCellValue(headerRow.getCell(column)),
                    "unexpected header in " + sheet.getSheetName() + " column " + column);
        }
    }

    private void assertNonBlankCells(Row row, DataFormatter formatter, int... columns) {
        for (int column : columns) {
            assertFalse(isBlank(formatter.formatCellValue(row.getCell(column))),
                    "expected a value in column " + column + " at row " + row.getRowNum());
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

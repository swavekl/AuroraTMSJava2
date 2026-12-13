package com.auroratms.draw.generation;

import com.auroratms.draw.DrawItem;
import com.auroratms.draw.DrawType;
import com.auroratms.draw.generation.singleelim.SingleEliminationEntriesConverter;
import com.auroratms.draw.generation.singleelim.BracketGenerator;
import com.auroratms.draw.generation.singleelim.BracketLine;
import com.auroratms.event.*;
import com.auroratms.tournamentevententry.TournamentEventEntry;
import com.auroratms.tournamentevententry.doubles.DoublesPair;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

public class DoublesSingleEliminationDrawsGeneratorTest extends AbstractDoublesDrawsGeneratorTest {

    @Test
    public void testDraws () {
        testDrawGeneration(0, 4);
    }

    @Test
    public void testEachGroupsFirstAndSecondPlaceAreInOppositeBracketHalves() {
        // Covers a direct 4-team bracket, an 8-team bracket, and a 16-slot bracket with byes.
        for (int groupCount : List.of(2, 4, 5)) {
            List<DrawItem> qualifiers = new ArrayList<>();
            for (int group = 1; group <= groupCount; group++) {
                qualifiers.add(rrQualifier(group, 1));
                qualifiers.add(rrQualifier(group, 2));
            }

            SingleEliminationEntriesConverter.orderAdvancingDrawItems(qualifiers);
            assertFirstPlacesAreAssignedBeforeSecondPlaces(qualifiers, groupCount);
            assertGroupFinishesOppositeHalves(qualifiers, groupCount);
            if (groupCount == 2) {
                assertTwoGroupCrossoverMatchups(qualifiers);
            }
        }
    }

    @Test
    public void testGeneratorAssignsAllGroupWinnersBeforeRunnersUpWhenInputIsShuffled() {
        TournamentEvent tournamentEvent = makeTournamentEventEntity(0, false);
        List<TournamentEventEntry> allEntries = makeDoublesTournamentEntriesList(153L, tournamentEvent.getId());
        Map<Long, PlayerDrawInfo> playerInfo = makeDoublesPlayerDrawInfos();
        List<DoublesPair> pairs = makeDoublesPairs(tournamentEvent);
        List<Long> pairOrder = List.of(52L, 54L, 56L, 53L); // winner 1, runner 1, runner 2, winner 2
        Map<Long, int[]> finishByPair = Map.of(
                52L, new int[]{1, 1},
                53L, new int[]{2, 1},
                54L, new int[]{1, 2},
                56L, new int[]{2, 2});

        List<TournamentEventEntry> shuffledEntries = new ArrayList<>();
        for (long pairId : pairOrder) {
            DoublesPair pair = pairs.stream().filter(candidate -> candidate.getId() == pairId).findFirst().orElseThrow();
            TournamentEventEntry playerA = allEntries.stream()
                    .filter(entry -> entry.getId().equals(pair.getPlayerAEventEntryFk())).findFirst().orElseThrow();
            TournamentEventEntry playerB = allEntries.stream()
                    .filter(entry -> entry.getId().equals(pair.getPlayerBEventEntryFk())).findFirst().orElseThrow();
            shuffledEntries.add(playerA);
            shuffledEntries.add(playerB);
            int[] finish = finishByPair.get(pairId);
            playerInfo.get(playerA.getTournamentEntryFk()).setRRGroupNum(finish[0]);
            playerInfo.get(playerA.getTournamentEntryFk()).setRRGroupPlace(finish[1]);
            playerInfo.get(playerB.getTournamentEntryFk()).setRRGroupNum(finish[0]);
            playerInfo.get(playerB.getTournamentEntryFk()).setRRGroupPlace(finish[1]);
        }

        TournamentEventRound seRound = tournamentEvent.getRoundsConfiguration().getRounds().get(1);
        TournamentEventRoundDivision seDivision = seRound.getDivisions().get(0);
        DoublesSingleEliminationDrawsGenerator generator = new DoublesSingleEliminationDrawsGenerator(
                tournamentEvent, seRound, seDivision);
        generator.setDoublesPairs(pairs);
        List<DrawItem> generated = generator.generateDraws(shuffledEntries, playerInfo, List.of());

        Map<Integer, Long> seedToPair = new java.util.HashMap<>();
        generated.stream().filter(item -> item.getSeSeedNumber() > 0)
                .forEach(item -> seedToPair.put(item.getSeSeedNumber(), item.getDoublesPairId()));
        assertEquals(52L, seedToPair.get(1));
        assertEquals(53L, seedToPair.get(2));
        assertEquals(54L, seedToPair.get(3));
        assertEquals(56L, seedToPair.get(4));

        Map<Integer, Long> lineToPair = new java.util.HashMap<>();
        generated.stream().filter(item -> item.getSeSeedNumber() > 0 &&
                        item.getSingleElimLineNum() > 0 && item.getSingleElimLineNum() <= 4)
                .forEach(item -> lineToPair.put(item.getSingleElimLineNum(), item.getDoublesPairId()));
        assertEquals(52L, lineToPair.get(1));
        assertEquals(56L, lineToPair.get(2));
        assertEquals(54L, lineToPair.get(3));
        assertEquals(53L, lineToPair.get(4));
    }

    private void assertFirstPlacesAreAssignedBeforeSecondPlaces(List<DrawItem> qualifiers, int groupCount) {
        for (int index = 0; index < qualifiers.size(); index++) {
            int expectedPlace = index < groupCount ? 1 : 2;
            assertEquals(expectedPlace, qualifiers.get(index).getPlaceInGroup(),
                    "seed order must place every group winner before any runner-up");
        }
    }

    private void assertTwoGroupCrossoverMatchups(List<DrawItem> qualifiers) {
        BracketLine[] bracketLines = new BracketGenerator(qualifiers.size()).generateBracket();
        Map<Integer, DrawItem> seedToQualifier = new java.util.HashMap<>();
        for (int i = 0; i < qualifiers.size(); i++) {
            seedToQualifier.put(i + 1, qualifiers.get(i));
        }

        DrawItem firstMatchTop = seedToQualifier.get(bracketLines[0].getSeedNumber());
        DrawItem firstMatchBottom = seedToQualifier.get(bracketLines[1].getSeedNumber());
        DrawItem secondMatchTop = seedToQualifier.get(bracketLines[2].getSeedNumber());
        DrawItem secondMatchBottom = seedToQualifier.get(bracketLines[3].getSeedNumber());
        assertEquals(1, firstMatchTop.getGroupNum());
        assertEquals(1, firstMatchTop.getPlaceInGroup());
        assertEquals(2, firstMatchBottom.getGroupNum());
        assertEquals(2, firstMatchBottom.getPlaceInGroup());
        assertEquals(1, secondMatchTop.getGroupNum());
        assertEquals(2, secondMatchTop.getPlaceInGroup());
        assertEquals(2, secondMatchBottom.getGroupNum());
        assertEquals(1, secondMatchBottom.getPlaceInGroup());
    }

    private void assertGroupFinishesOppositeHalves(List<DrawItem> qualifiers, int groupCount) {
        BracketLine[] bracketLines = new BracketGenerator(qualifiers.size()).generateBracket();
        Map<Integer, Integer> seedToHalf = new java.util.HashMap<>();
        for (int line = 0; line < bracketLines.length; line++) {
            seedToHalf.put(bracketLines[line].getSeedNumber(), line < bracketLines.length / 2 ? 0 : 1);
        }

        for (int group = 1; group <= groupCount; group++) {
            int firstPlaceSeed = -1;
            int secondPlaceSeed = -1;
            for (int i = 0; i < qualifiers.size(); i++) {
                DrawItem qualifier = qualifiers.get(i);
                if (qualifier.getGroupNum() == group && qualifier.getPlaceInGroup() == 1) {
                    firstPlaceSeed = i + 1;
                } else if (qualifier.getGroupNum() == group && qualifier.getPlaceInGroup() == 2) {
                    secondPlaceSeed = i + 1;
                }
            }
            assertNotEquals(seedToHalf.get(firstPlaceSeed), seedToHalf.get(secondPlaceSeed),
                    "group " + group + " must have its first and second place teams in opposite halves");
        }
    }

    private DrawItem rrQualifier(int group, int place) {
        DrawItem drawItem = new DrawItem();
        drawItem.setDrawType(DrawType.ROUND_ROBIN);
        drawItem.setGroupNum(group);
        drawItem.setPlaceInGroup(place);
        return drawItem;
    }

    private void testDrawGeneration(int numTeamsToSeed, int expectedGroups) {
        TournamentEvent tournamentEvent = makeTournamentEventEntity(numTeamsToSeed, false);

        List<TournamentEventEntry> eventEntries = makeDoublesTournamentEntriesList(153L, tournamentEvent.getId());

        Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo = makeDoublesPlayerDrawInfos();

        List<DoublesPair> doublesPairList = makeDoublesPairs(tournamentEvent);

        // first event draw
        List<DrawItem> existingDrawItems = new ArrayList<>();

        TournamentRoundsConfiguration roundsConfiguration = tournamentEvent.getRoundsConfiguration();
        List<TournamentEventRound> rounds = roundsConfiguration.getRounds();
        TournamentEventRound rrRound = rounds.get(0);
        TournamentEventRoundDivision rrDivision = rrRound.getDivisions().get(0);

        IDrawsGenerator rrRoundGenerator = DrawGeneratorFactory.makeGenerator(tournamentEvent, rrRound, rrDivision);
        ((DoublesSnakeDrawsGenerator)rrRoundGenerator).setDoublesPairs(doublesPairList);

        List<DrawItem> rrDrawItems = rrRoundGenerator.generateDraws(eventEntries, entryIdToPlayerDrawInfo, existingDrawItems);
        assertEquals(14, rrDrawItems.size(), "wrong number of draws");

        // now test the single elimination draws generation
        // pick top n teams to advance and get their entries
        List<TournamentEventEntry> seEventEntries = SingleEliminationEntriesConverter.generateSEEventEntriesFromDraws(
                rrDrawItems, eventEntries, tournamentEvent, entryIdToPlayerDrawInfo);
        assertEquals(8, seEventEntries.size(), "wrong number of advancing player entries");

        TournamentEventRound seRound = rounds.get(1);
        TournamentEventRoundDivision seDivision = seRound.getDivisions().get(0);

        // make SE draws
        IDrawsGenerator seRoundGenerator = DrawGeneratorFactory.makeGenerator(tournamentEvent, seRound, seDivision);
        assertNotNull(seRoundGenerator, "SE rrRound generator is null");
        ((DoublesSingleEliminationDrawsGenerator)seRoundGenerator).setDoublesPairs(doublesPairList);

        List<DrawItem> seDrawItems = seRoundGenerator.generateDraws(seEventEntries, entryIdToPlayerDrawInfo, existingDrawItems);
        assertEquals(6, seDrawItems.size(), "wrong number of SE draw lines");
    }
}

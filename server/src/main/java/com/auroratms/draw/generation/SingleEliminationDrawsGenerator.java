package com.auroratms.draw.generation;

import com.auroratms.draw.DrawItem;
import com.auroratms.draw.DrawType;
import com.auroratms.draw.generation.singleelim.BracketGenerator;
import com.auroratms.draw.generation.singleelim.BracketLine;
import com.auroratms.draw.generation.singleelim.EntrySorter;
import com.auroratms.draw.generation.singleelim.GeographicalDistanceCalculator;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventRound;
import com.auroratms.event.TournamentEventRoundDivision;
import com.auroratms.tournamentevententry.TournamentEventEntry;

import java.util.*;

/**
 * Draws generator for single elimination type of event or later round of round robin event
 */
public class SingleEliminationDrawsGenerator extends AbstractDrawsGenerator implements IDrawsGenerator {

    public SingleEliminationDrawsGenerator(TournamentEvent tournamentEvent, TournamentEventRound tournamentEventRound, TournamentEventRoundDivision tournamentEventRoundDivision) {
        super(tournamentEvent, tournamentEventRound, tournamentEventRoundDivision);
    }

    @Override
    public List<DrawItem> generateDraws(List<TournamentEventEntry> eventEntries,
                                        Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                        List<DrawItem> existingDrawItems) {
        int numEntries = eventEntries.size();
        BracketGenerator bracketGenerator = new BracketGenerator(numEntries);
        BracketLine[] bracketLines = bracketGenerator.generateBracket();
        int requiredByes = bracketGenerator.getRequiredByes();

        // place players into the bracket
        return placePlayers(bracketLines, eventEntries, entryIdToPlayerDrawInfo, requiredByes);
    }

    /**
     * @param bracketLines
     * @param eventEntries
     * @param entryIdToPlayerDrawInfo
     * @param requiredByes
     * @return
     */
    private List<DrawItem> placePlayers(BracketLine[] bracketLines,
                                        List<TournamentEventEntry> eventEntries,
                                        Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo, int requiredByes) {

        DrawItem[] drawItemsArray = new DrawItem[bracketLines.length];
        int participantsCount = eventEntries.size();
        int rounds = (int) Math.ceil(Math.log(participantsCount) / Math.log(2));
        boolean roundRobinQualifiers = haveBalancedRoundRobinQualifiers(bracketLines, eventEntries, entryIdToPlayerDrawInfo);

        if (roundRobinQualifiers) {
            placeRoundRobinQualifiersByHalf(bracketLines, eventEntries, entryIdToPlayerDrawInfo, drawItemsArray);
        } else {
            EntrySorter sorter = new EntrySorter(entryIdToPlayerDrawInfo);
            eventEntries = sorter.sortEntries(eventEntries, requiredByes);

            // Separate players into normalized seed batches, then place within each batch
            // to maximize geographic separation.
            int previousSublistEnd = 0;
            int playerSeedNum = 1;
            for (int round = 1; round <= rounds; round++) {
                int power = (round <= 2) ? 1 : round - 1;
                int batchSize = (int) Math.pow(2, power);
//            System.out.println("batchSize = " + batchSize + " round = " + round);
                int sublistStart = previousSublistEnd;
                int subListEnd = Math.min(sublistStart + batchSize, eventEntries.size());
//            System.out.println("playerSeedNum = " + playerSeedNum+ " batchSize = " + batchSize + " sublistStart = " + sublistStart + " subListEnd = " + subListEnd);
                List<TournamentEventEntry> entriesSubList = eventEntries.subList(sublistStart, subListEnd);

                placePlayersFromSublistSeparateGeographically(playerSeedNum, entriesSubList, entryIdToPlayerDrawInfo, bracketLines, drawItemsArray, batchSize);

                previousSublistEnd = subListEnd;
                playerSeedNum += batchSize;
            }
        }
        return finishDraw(bracketLines, drawItemsArray, requiredByes, rounds);
    }

    private List<DrawItem> finishDraw(BracketLine[] bracketLines, DrawItem[] drawItemsArray,
                                      int requiredByes, int rounds) {
        // place byes if any
        if (requiredByes > 0) {
            for (int i = 0; i < bracketLines.length; i++) {
                BracketLine bracketLine = bracketLines[i];
                if (bracketLine.isBye() && bracketLine.getByeSeedNumber() <= requiredByes) {
                    drawItemsArray[i] = makeByeLine(bracketLine);
                }
            }
        }

        int roundOf = (int)Math.pow(2, rounds);

        // convert to draw items list
        List<DrawItem> drawItems = new ArrayList<>(bracketLines.length);
        int singleElimLineNum = 1;
        for (DrawItem drawItem : drawItemsArray) {
            if (drawItem != null) {
                drawItem.setSingleElimLineNum(singleElimLineNum);
                drawItem.setRound(roundOf);
                drawItems.add(drawItem);
                singleElimLineNum++;
            } else {
                System.out.println("draw item is null");
            }
        }

        List<DrawItem> drawItemsForLaterRounds = addDrawItemsForLaterRounds(roundOf, drawItems);
        drawItems.addAll(drawItemsForLaterRounds);

        return drawItems;
    }

    private void placeRoundRobinQualifiersByHalf(BracketLine[] bracketLines,
                                                  List<TournamentEventEntry> eventEntries,
                                                  Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                                  DrawItem[] drawItemsArray) {
        List<List<Integer>> positionsByHalf = List.of(new ArrayList<>(), new ArrayList<>());
        int halfLength = bracketLines.length / 2;
        for (int line = 0; line < bracketLines.length; line++) {
            if (!bracketLines[line].isBye()) {
                positionsByHalf.get(line < halfLength ? 0 : 1).add(line);
            }
        }

        List<TournamentEventEntry> winners = new ArrayList<>();
        List<TournamentEventEntry> runnersUp = new ArrayList<>();
        for (TournamentEventEntry eventEntry : eventEntries) {
            PlayerDrawInfo playerDrawInfo = entryIdToPlayerDrawInfo.get(eventEntry.getTournamentEntryFk());
            if (playerDrawInfo.getRRGroupPlace() == 1) {
                winners.add(eventEntry);
            } else {
                runnersUp.add(eventEntry);
            }
        }

        EntrySorter sorter = new EntrySorter(entryIdToPlayerDrawInfo);
        winners = sorter.sortEntries(winners, 0);
        runnersUp = sorter.sortEntries(runnersUp, 0);
        placeGeographicallyWithinHalf(winners, positionsByHalf.get(0), 0, bracketLines,
                drawItemsArray, entryIdToPlayerDrawInfo);
        placeGeographicallyWithinHalf(runnersUp, positionsByHalf.get(1), halfLength, bracketLines,
                drawItemsArray, entryIdToPlayerDrawInfo);
    }

    private void placeGeographicallyWithinHalf(List<TournamentEventEntry> entries,
                                               List<Integer> candidatePositions,
                                               int halfStart,
                                               BracketLine[] bracketLines,
                                               DrawItem[] drawItemsArray,
                                               Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        List<Integer> availablePositions = new ArrayList<>(candidatePositions);
        List<Integer> placedPositions = new ArrayList<>();
        GeographicalDistanceCalculator distanceCalculator = new GeographicalDistanceCalculator();
        for (TournamentEventEntry entry : entries) {
            PlayerDrawInfo playerDrawInfo = entryIdToPlayerDrawInfo.get(entry.getTournamentEntryFk());
            int bestPosition = -1;
            int bestScore = Integer.MIN_VALUE;
            for (int candidatePosition : availablePositions) {
                int score = 0;
                for (int placedPosition : placedPositions) {
                    DrawItem placedDrawItem = drawItemsArray[placedPosition];
                    PlayerDrawInfo placedPlayer = entryIdToPlayerDrawInfo.get(placedDrawItem.getEntryId());
                    int distance = distanceCalculator.getDistance(playerDrawInfo, placedPlayer);
                    score += distance * 100;

                    int candidateLocalPosition = candidatePosition - halfStart;
                    int placedLocalPosition = placedPosition - halfStart;
                    if (candidateLocalPosition / 2 == placedLocalPosition / 2) {
                        score -= 30;
                    } else if (candidateLocalPosition / 4 == placedLocalPosition / 4) {
                        score -= 10;
                    }
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestPosition = candidatePosition;
                }
            }

            DrawItem drawItem = makeDrawItem(this.tournamentEvent.getId(), 0, 0,
                    playerDrawInfo, DrawType.SINGLE_ELIMINATION, entry.getTournamentEntryFk());
            drawItem.setGroupNum(playerDrawInfo.getRRGroupNum());
            drawItem.setSeSeedNumber(bracketLines[bestPosition].getSeedNumber());
            drawItemsArray[bestPosition] = drawItem;
            availablePositions.remove(Integer.valueOf(bestPosition));
            placedPositions.add(bestPosition);
        }
    }

    private boolean haveBalancedRoundRobinQualifiers(BracketLine[] bracketLines,
                                                     List<TournamentEventEntry> eventEntries,
                                                     Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        if (eventEntries.isEmpty()) {
            return false;
        }
        Map<Integer, List<Integer>> groupToPlaces = new HashMap<>();
        for (TournamentEventEntry eventEntry : eventEntries) {
            PlayerDrawInfo playerDrawInfo = entryIdToPlayerDrawInfo.get(eventEntry.getTournamentEntryFk());
            if (playerDrawInfo == null || playerDrawInfo.getRRGroupNum() <= 0 || playerDrawInfo.getRRGroupPlace() <= 0) {
                return false;
            }
            groupToPlaces.computeIfAbsent(playerDrawInfo.getRRGroupNum(), ignored -> new ArrayList<>())
                    .add(playerDrawInfo.getRRGroupPlace());
        }
        boolean hasTwoPerGroup = groupToPlaces.values().stream()
                .allMatch(places -> places.size() == 2 && places.contains(1) && places.contains(2));
        if (!hasTwoPerGroup) {
            return false;
        }
        int halfLength = bracketLines.length / 2;
        int firstHalfSlots = 0;
        int secondHalfSlots = 0;
        for (int line = 0; line < bracketLines.length; line++) {
            if (!bracketLines[line].isBye()) {
                if (line < halfLength) {
                    firstHalfSlots++;
                } else {
                    secondHalfSlots++;
                }
            }
        }
        return firstHalfSlots == groupToPlaces.size() && secondHalfSlots == groupToPlaces.size();
    }

    /**
     * Places players with the same normalized seed number in the array of draw lines
     *
     * @param playerSeedNum           seed number of the first player in the batch
     * @param entriesSubList          subset of entries that needs to be put into draw lines
     * @param entryIdToPlayerDrawInfo map of tournament entry ids to player draw infos
     * @param bracketLines            bracket lines telling us where to place the players with given seed numbers
     * @param drawItemsArray          array of draw items where we add player's draw items
     */
    private void placePlayersFromSublist(int playerSeedNum,
                                         List<TournamentEventEntry> entriesSubList,
                                         Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                         BracketLine[] bracketLines,
                                         DrawItem[] drawItemsArray) {
        long eventFk = this.tournamentEvent.getId();
        int currentPlayerSeedNum = playerSeedNum;
        for (TournamentEventEntry eventEntry : entriesSubList) {
            long entryId = eventEntry.getTournamentEntryFk();
//            System.out.println("currentPlayerSeedNum = " + currentPlayerSeedNum);
            // find bracket line for this seed
            for (int i = 0; i < bracketLines.length; i++) {
                BracketLine bracketLine = bracketLines[i];
                if (bracketLine.getSeedNumber() == currentPlayerSeedNum) {
//                    System.out.println("found bracket line for seed number at index " + i);
                    PlayerDrawInfo playerDrawInfo = entryIdToPlayerDrawInfo.get(entryId);
                    if (playerDrawInfo != null) {
                        DrawItem drawItem = makeDrawItem(eventFk, 0, 0,
                                playerDrawInfo,
                                DrawType.SINGLE_ELIMINATION, entryId);
                        drawItemsArray[i] = drawItem;

                        drawItem.setGroupNum(playerDrawInfo.getRRGroupNum());
                        drawItem.setSeSeedNumber(currentPlayerSeedNum);

                        currentPlayerSeedNum++;
                    }
                    break;
                }
            }
        }
    }

    /**
     * Places players with the same normalized seed number in the array of draw lines
     *
     * @param playerSeedNum           seed number of the first player in the batch
     * @param entriesSubList          subset of entries that needs to be put into draw lines
     * @param entryIdToPlayerDrawInfo map of tournament entry ids to player draw infos
     * @param bracketLines            bracket lines telling us where to place the players with given seed numbers
     * @param drawItemsArray          array of draw items where we add player's draw items
     * @param numSections             number of sections that the players in the entriesSublist are to be placed in
     */
    private void placePlayersFromSublistSeparateGeographically(int playerSeedNum,
                                                               List<TournamentEventEntry> entriesSubList,
                                                               Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                                               BracketLine[] bracketLines,
                                                               DrawItem[] drawItemsArray,
                                                               int numSections) {
        long eventFk = this.tournamentEvent.getId();
        int currentPlayerSeedNum = playerSeedNum;
//        System.out.println("================================");
//        System.out.println("entriesSubList.size = " + entriesSubList.size());
        for (TournamentEventEntry eventEntry : entriesSubList) {
            long entryId = eventEntry.getTournamentEntryFk();
            PlayerDrawInfo playerDrawInfo = entryIdToPlayerDrawInfo.get(entryId);
            if (playerDrawInfo != null) {
                int i = 0;
                if (playerSeedNum == 1) {
                    // place players 1 & 2 into first / last lines because there is no one in the list yet
                    i = (currentPlayerSeedNum == 1) ? 0 : drawItemsArray.length - 1;
                } else {
                    // calculate the spot with highest separation e.g. club is 1, city is 2, state is 3 etc.
                    // the higher number the
                    i = calculateHighestSeparationSpot(drawItemsArray, numSections, playerDrawInfo, entryIdToPlayerDrawInfo, bracketLines, playerSeedNum);
                }
                DrawItem drawItem = makeDrawItem(eventFk, 0, 0,
                        playerDrawInfo,
                        DrawType.SINGLE_ELIMINATION, entryId);
                drawItemsArray[i] = drawItem;

                drawItem.setGroupNum(playerDrawInfo.getRRGroupNum());
                drawItem.setSeSeedNumber(currentPlayerSeedNum);

                currentPlayerSeedNum++;
            }
        }
    }

    /**
     * @param drawItemsArray
     * @param numSections
     * @param playerDrawInfo
     * @param entryIdToPlayerDrawInfo
     * @param bracketLines
     * @param playerSeedNum
     * @return
     */
    private int calculateHighestSeparationSpot(DrawItem[] drawItemsArray,
                                               int numSections,
                                               PlayerDrawInfo playerDrawInfo,
                                               Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                               BracketLine[] bracketLines,
                                               int playerSeedNum) {
        // this.dumpDraw(drawItemsArray, bracketLines);

        // find the sections with players from same geography and avoid those sections of the draw when placing this player
        Map<Integer, Integer> sectionsToAvoid = sectionsToAvoid(playerDrawInfo, drawItemsArray, entryIdToPlayerDrawInfo);
        int maxDistanceIndex = getMaxDistanceIndex(drawItemsArray, numSections, playerDrawInfo, entryIdToPlayerDrawInfo, bracketLines, sectionsToAvoid);
        // if unable to place player by avoiding sections try to place him anywhere (don't avoid any sections)
        if (maxDistanceIndex == -1) {
            maxDistanceIndex = getMaxDistanceIndex(drawItemsArray, numSections, playerDrawInfo, entryIdToPlayerDrawInfo, bracketLines, new HashMap<>());
        }
        if (maxDistanceIndex == -1) {
            throw new RuntimeException("unable to calculate distance for player " + playerDrawInfo.getPlayerName());
        }
//        System.out.println("placing player " + playerDrawInfo.getPlayerName() + " at index " + maxDistanceIndex); // + ", maxDistance = " + maxDistance);
//        System.out.println("===================================");

        return maxDistanceIndex;
    }

    private int getMaxDistanceIndex (DrawItem[] drawItemsArray,
                                     int numSections,
                                     PlayerDrawInfo playerDrawInfo,
                                     Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                     BracketLine[] bracketLines,
                                     Map<Integer, Integer> sectionsToAvoid) {

    int maxDistanceIndex = -1;
    int maxDistance = 0;
//        System.out.println("--------------------------------------------------------------------");
//        String playerState = playerDrawInfo.getState();
//        System.out.println("playerDrawInfo.getPlayerName() = " + playerDrawInfo.getPlayerName() + " \tfrom " + playerState + " seedNum " + playerSeedNum);

    //        System.out.println("numSections = " + numSections);
//        System.out.println("drawItemsArray.length = " + drawItemsArray.length);
    int sectionSize = drawItemsArray.length / numSections;
//        boolean start = true;
//        System.out.println("sectionSize = " + sectionSize);
    // divide draws array into num sections

    //        for (int i = 0; i < numSections; i++) {
    // in 8 sections - first fill the 0, 2, 4, 6 then odd number sections 1, 3, 5, 7
    int[] sectionsToVisit = createSectionsVisitOrder(numSections);
        for (int i = 0; i < sectionsToVisit.length; i++) {
            int sectionNumber = sectionsToVisit[i];
//            System.out.println("sectionNumber = " + sectionNumber);
            boolean start = ((sectionNumber % 2) == 0);
//            System.out.println("start = " + start);
            // alternate getting players from beginning of the section, then the end, then beginning and so on
            int sectionStart = sectionNumber * sectionSize;
            int sectionEnd = sectionStart + sectionSize - 1;
            int existingPlayerPosition = (start) ? sectionStart : (sectionStart + sectionSize - 1);
            int newPlayerPosition = (!start) ? sectionStart : (sectionStart + sectionSize - 1);
//            start = !start;

            if (avoidSection(sectionStart, sectionEnd, sectionsToAvoid)) {
//                System.out.println("avoided section sectionStart = " + sectionStart +" sectionEnd = " + sectionEnd);
                continue;
            }

            boolean isAlreadyTaken = (drawItemsArray[newPlayerPosition] != null);
            boolean isBye = bracketLines[newPlayerPosition].isBye();
//            System.out.println("isAlreadyTaken = " + isAlreadyTaken);
//            System.out.println("isBye = " + isBye);
            if (!isBye && !isAlreadyTaken) {
                System.out.println("testing sectionNumber " + sectionNumber);
                if (existingPlayerPosition < drawItemsArray.length) {
                    DrawItem drawItem = drawItemsArray[existingPlayerPosition];
                    if (drawItem != null) {
                        long entryId = drawItem.getEntryId();
                        PlayerDrawInfo placedPlayerDrawInfo = entryIdToPlayerDrawInfo.get(entryId);
                        if (placedPlayerDrawInfo != null) {
                            System.out.println("existingPlayerPosition = " + existingPlayerPosition + " player " + placedPlayerDrawInfo.getPlayerName() + " \tfrom " + placedPlayerDrawInfo.getState());
                            System.out.println("newPlayerPosition      = " + newPlayerPosition);
                            // check if placed player is from the same club or city/state
                            GeographicalDistanceCalculator calculator = new GeographicalDistanceCalculator();
                            int distance = calculator.getDistance(placedPlayerDrawInfo, playerDrawInfo);
//                            System.out.println("distance = " + distance);
                            // from same club, city state or state
                            if (distance > maxDistance) {
                                maxDistance = distance;
                                maxDistanceIndex = newPlayerPosition;
                            }
                        }
                    }
                }
            }
        }
        return maxDistanceIndex;
    }

    /**
     * Creates order in which sections should be visited for best sprading of players
     *
     * @param numSections number of sections to visit
     * @return array of section indexes
     */
    private int[] createSectionsVisitOrder(int numSections) {
        // in 8 sections - first visit the 0, 2, 4, 6 section
        int[] sectionsToVisit = new int[numSections];
        int currentSpot = 0;
        for (int i = 0; i < numSections; i++) {
            if ((i % 2) == 0) {
                sectionsToVisit[currentSpot] = i;
                currentSpot++;
            }
        }
        // then odd number sections 1, 3, 5, 7 in reverse order e.g. 7, 5, 3, 1
        for (int i = 0; i < numSections; i++) {
//            if ((i % 2) > 0) {
//                sectionsToVisit[currentSpot] = i;
//                currentSpot++;
//            }
            if (((numSections - i) % 2) > 0) {
//                System.out.println("reverse i = " + (numSections - i));
                sectionsToVisit[currentSpot] = (numSections - i);
                currentSpot++;
            }
        }
//        System.out.print(sectionsToVisit.length + " sectionsToVisit = [");
//        for (int i = 0; i < sectionsToVisit.length; i++) {
//            int sectionNumber = sectionsToVisit[i];
//            System.out.print(sectionNumber + ", ");
//        }
//        System.out.println("]");
        return sectionsToVisit;
    }

    /**
     * Test if this section should be avoided because it contains a player from this geogrpahy already
     *
     * @param sectionStart    section start index (0 based)
     * @param sectionEnd      section end index
     * @param sectionsToAvoid map of section start index to end indexes of sections to avoid
     * @return
     */
    private boolean avoidSection(int sectionStart, int sectionEnd, Map<Integer, Integer> sectionsToAvoid) {
        boolean avoid = false;
        for (Map.Entry<Integer, Integer> sectionToAvoidStartEnd : sectionsToAvoid.entrySet()) {
            Integer avoidStart = sectionToAvoidStartEnd.getKey();
            Integer avoidEnd = sectionToAvoidStartEnd.getValue();
            if (sectionStart >= avoidStart && sectionEnd <= avoidEnd) {
                avoid = true;
                break;
            }
        }
        return avoid;
    }

    /**
     * Calculate how many sections we should test considering the nth player from the same geography being placed in draw already
     * E.g. if there is only one player from same geography already placed then consider 2 sections (i.e. halfves) - on eof them wil not
     * have a player from this geography
     * if there are 2 or 3 players from same geography then 4 sections will allow to place the next player,
     * 4 - 7 players then 8 sections,  Number of sections are powers of 2
     *
     * @param playerDrawInfo this player draw information which includes geography
     * @param drawItemsArray array of items for size
     * @return
     */
    private int calculateNumSectionsForTesting(PlayerDrawInfo playerDrawInfo, DrawItem[] drawItemsArray) {
        int numSectionsToTest = 1;
        String playerState = playerDrawInfo.getState();
        if (playerState != null) {
            int nthPlayerFromGeography = 1;  // count this player as 1
            for (DrawItem drawItem : drawItemsArray) {
                if (drawItem != null) {
                    nthPlayerFromGeography += (playerState.equals(drawItem.getState())) ? 1 : 0;
                }
            }
//        System.out.println("nthPlayerFromGeography = " + nthPlayerFromGeography);

            for (int power = 1; power < 6; power++) {
                int pwr = (int) Math.pow(2, power);
                if (nthPlayerFromGeography <= pwr) {
                    numSectionsToTest = pwr;
                    break;
                }
            }
        } else {
            // let's try every section
            numSectionsToTest = drawItemsArray.length / 2;
        }
        return numSectionsToTest;
    }

    /**
     * Find sections which should be avoided because they contain player from same geography
     *
     * @param playerDrawInfo
     * @param drawItemsArray
     * @param entryIdToPlayerDrawInfo
     * @return
     */
    private Map<Integer, Integer> sectionsToAvoid(PlayerDrawInfo playerDrawInfo, DrawItem[] drawItemsArray, Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        // calculate number of sections to test if there is already a player from that same club or city/state
        int numSectionsToTest = calculateNumSectionsForTesting(playerDrawInfo, drawItemsArray);
        Map<Integer, Integer> sectionsToAvoid = new HashMap<>();

        int sectionSize = drawItemsArray.length / numSectionsToTest;
//        System.out.println("numSectionsToTest = " + numSectionsToTest);
        // now test which sections should be avoided since they have players from this geography
        for (int i = 0; i < numSectionsToTest; i++) {
            int sectionStart = i * sectionSize;
            int sectionEnd = sectionStart + sectionSize - 1;
//            System.out.println("Start, End = " + sectionStart + ", " + sectionEnd);
            for (int j = sectionStart; j <= sectionEnd; j++) {
                DrawItem drawItem = drawItemsArray[j];
                if (drawItem != null) {
                    long entryId = drawItem.getEntryId();
                    PlayerDrawInfo placedPlayerDrawInfo = entryIdToPlayerDrawInfo.get(entryId);
                    GeographicalDistanceCalculator calculator = new GeographicalDistanceCalculator();
                    int distance = calculator.getDistance(placedPlayerDrawInfo, playerDrawInfo);
//                    System.out.println(placedPlayerDrawInfo.getPlayerName() + " state " + placedPlayerDrawInfo.getState() + " dist " + distance);
                    // same club = 1, same city/state 2 or 3
                    if (distance <= 3) {
                        sectionsToAvoid.put(sectionStart, sectionEnd);
                        break;
                    }
                }
            }
        }
//        System.out.println("Sections to avoid -- Begin");
//        for (Map.Entry<Integer, Integer> range : sectionsToAvoid.entrySet()) {
//            int sectionStart = range.getKey();
//            int sectionEnd = range.getValue();
//            System.out.println("Start, End = " + sectionStart + ", " + sectionEnd);
//        }
//        System.out.println("Sections to avoid -- End");
        return sectionsToAvoid;
    }

    /**
     * Makes empty draws for later rounds of single elimination rounds after the initial players are placed
     *
     * @param firstRoundOf round of 32, 16 that this remaining rounds start with
     * @param firstRoundDrawItems
     * @return
     */
    private List<DrawItem> addDrawItemsForLaterRounds(int firstRoundOf, List<DrawItem> firstRoundDrawItems) {
        List<DrawItem> laterRoundsDrawItems = new ArrayList<>(firstRoundOf);
        int additionalRounds = (int) (Math.log(firstRoundOf / 2) / Math.log(2));
        for (int round = additionalRounds; round >= 1; round--) {
            int roundOf = (int) Math.pow(2, round);
            for (int playerNum = 0; playerNum < roundOf; playerNum++) {
                int groupNum = 1 + Math.floorDiv(playerNum, 2);
                int placeInGroup = (playerNum % 2 == 0) ? 1 : 2;
                int thisPlayerSingleElimLineNumber = playerNum + 1;

                // determine if any player gets a bye from the matches in the previous round which feed into this match
                // so we can propagate this player's player id to this round
                // but only in the second round not 3rd or fourth
                boolean playerAGetsBye = false;
                boolean playerBGetsBye = false;
                DrawItem playerADrawItem = null;
                DrawItem playerBDrawItem = null;
                if (roundOf == firstRoundOf / 2) {
                    int advancingPlayerSingleElimLineNumber = -1;
                    for (DrawItem drawItem : firstRoundDrawItems) {
                        // previous round group line 1 & 2 go to line #1 in this round,
                        // lines 3 & 4 to line # 2 in this round and so on
                        int targetLineNum = (int) Math.ceil((double)drawItem.getSingleElimLineNum() / 2);
                        if (targetLineNum == thisPlayerSingleElimLineNumber) {
                            // this draw item is for bye, find out if the player who gets a bye is A or B
                            if (drawItem.getByeNum() != 0) {
                                // odd line number is a bye e.g. 1, 3 then it's the player on the next line i.e. B who advances
                                playerBGetsBye = ((drawItem.getSingleElimLineNum() % 2) == 1);
                                if (playerBGetsBye) {
                                    advancingPlayerSingleElimLineNumber = drawItem.getSingleElimLineNum() + 1;
                                    break;
                                }
                                // even line number is a bye 2, 4, then it's the player on the previous line i.e. A who advances
                                playerAGetsBye = ((drawItem.getSingleElimLineNum() % 2) == 0);
                                if (playerAGetsBye) {
                                    advancingPlayerSingleElimLineNumber = drawItem.getSingleElimLineNum() - 1;
                                    break;
                                }
                            }
                        }
                    }

                    // now find the player from this line number
                    if (advancingPlayerSingleElimLineNumber != -1) {
                        for (DrawItem drawItem : firstRoundDrawItems) {
                            if (drawItem.getSingleElimLineNum() == advancingPlayerSingleElimLineNumber) {
                                if (playerAGetsBye) {
                                    playerADrawItem = drawItem;
                                }
                                if (playerBGetsBye) {
                                    playerBDrawItem = drawItem;
                                }
                                break;
                            }
                        }
                    }
                }

                PlayerDrawInfo tbdPlayerDrawInfo = new PlayerDrawInfo();
                if (playerAGetsBye && playerADrawItem != null) {
                    tbdPlayerDrawInfo.setPlayerName(playerADrawItem.getPlayerName());
                    tbdPlayerDrawInfo.setProfileId(playerADrawItem.getPlayerId());
                    tbdPlayerDrawInfo.setRating(playerADrawItem.getRating());
                } else if (playerBGetsBye && playerBDrawItem != null) {
                    tbdPlayerDrawInfo.setPlayerName(playerBDrawItem.getPlayerName());
                    tbdPlayerDrawInfo.setProfileId(playerBDrawItem.getPlayerId());
                    tbdPlayerDrawInfo.setRating(playerBDrawItem.getRating());
                } else {
                    tbdPlayerDrawInfo.setPlayerName(DrawItem.TBD_PROFILE_ID);
                    tbdPlayerDrawInfo.setProfileId(DrawItem.TBD_PROFILE_ID);
                    tbdPlayerDrawInfo.setRating(0);
                }
                DrawItem drawItem = makeDrawItem(tournamentEvent.getId(), groupNum, placeInGroup,
                        tbdPlayerDrawInfo, DrawType.SINGLE_ELIMINATION, 0L);
                drawItem.setSingleElimLineNum(thisPlayerSingleElimLineNumber);
                drawItem.setRound(roundOf);
                drawItem.setByeNum(0);
                laterRoundsDrawItems.add(drawItem);
            }
        }

        if (this.tournamentEventRoundDivision.isPlay3rd4thPlace()) {
            PlayerDrawInfo tbdPlayerDrawInfo = new PlayerDrawInfo();
            tbdPlayerDrawInfo.setPlayerName(DrawItem.TBD_PROFILE_ID);
            tbdPlayerDrawInfo.setProfileId(DrawItem.TBD_PROFILE_ID);

            DrawItem drawItem3 = makeDrawItem(tournamentEvent.getId(), 2, 1,
                    tbdPlayerDrawInfo, DrawType.SINGLE_ELIMINATION, 0L);
            drawItem3.setSingleElimLineNum(3);
            drawItem3.setRound(2);
            laterRoundsDrawItems.add(drawItem3);

            DrawItem drawItem4 = makeDrawItem(tournamentEvent.getId(), 2, 2,
                    tbdPlayerDrawInfo, DrawType.SINGLE_ELIMINATION, 0L);
            drawItem4.setSingleElimLineNum(4);
            drawItem4.setRound(2);
            laterRoundsDrawItems.add(drawItem4);
        }

        return laterRoundsDrawItems;
    }

}

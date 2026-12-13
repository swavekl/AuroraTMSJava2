package com.auroratms.draw.generation.singleelim;

import com.auroratms.draw.DrawItem;
import com.auroratms.draw.generation.PlayerDrawInfo;
import com.auroratms.event.TournamentEvent;
import com.auroratms.tournamentevententry.TournamentEventEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Takes top n-advancing players from the round robin draws and makes single elimination event
 * entries from them
 */
public class SingleEliminationEntriesConverter {

    /** Order top two qualifiers so they cross with different groups in the bracket. */
    public static void orderAdvancingDrawItems(List<DrawItem> drawItems) {
        orderTopTwoByBracketSeeds(drawItems);
    }

    private static void orderTopTwoByBracketSeeds(List<DrawItem> drawItems) {
        if (drawItems.isEmpty()) {
            return;
        }
        Comparator<DrawItem> groupPlaceOrder = Comparator.comparing(DrawItem::getGroupNum)
                .thenComparing(DrawItem::getPlaceInGroup);
        List<DrawItem> firstPlaces = drawItems.stream()
                .filter(item -> item.getPlaceInGroup() == 1)
                .sorted(groupPlaceOrder)
                .toList();
        List<DrawItem> secondPlaces = drawItems.stream()
                .filter(item -> item.getPlaceInGroup() == 2)
                .sorted(groupPlaceOrder)
                .toList();
        Set<Integer> firstPlaceGroups = firstPlaces.stream()
                .map(DrawItem::getGroupNum)
                .collect(Collectors.toSet());
        Set<Integer> secondPlaceGroups = secondPlaces.stream()
                .map(DrawItem::getGroupNum)
                .collect(Collectors.toSet());

        int numEntries = drawItems.size();
        int groupCount = firstPlaces.size();
        if (groupCount == 0 || secondPlaces.size() != groupCount ||
                !firstPlaceGroups.equals(secondPlaceGroups) || numEntries != groupCount * 2) {
            sortByRoundRobinPlace(drawItems);
            return;
        }

        BracketLine[] bracketLines = new BracketGenerator(numEntries).generateBracket();
        Map<Integer, Integer> seedToHalf = new java.util.HashMap<>();
        Map<Integer, Integer> seedToOpponent = new java.util.HashMap<>();
        for (int line = 0; line < bracketLines.length; line++) {
            seedToHalf.put(bracketLines[line].getSeedNumber(), line < bracketLines.length / 2 ? 0 : 1);
            int opponentLine = (line % 2 == 0) ? line + 1 : line - 1;
            seedToOpponent.put(bracketLines[line].getSeedNumber(), bracketLines[opponentLine].getSeedNumber());
        }

        Map<Integer, Integer> groupToWinnerSeed = new java.util.TreeMap<>();
        for (int i = 0; i < firstPlaces.size(); i++) {
            groupToWinnerSeed.put(firstPlaces.get(i).getGroupNum(), i + 1);
        }
        Map<Integer, Integer> winnerSeedToGroup = new java.util.HashMap<>();
        groupToWinnerSeed.forEach((group, seed) -> winnerSeedToGroup.put(seed, group));

        List<DrawItem> orderedBySeed = new ArrayList<>(Collections.nCopies(numEntries, null));
        for (Map.Entry<Integer, Integer> winner : groupToWinnerSeed.entrySet()) {
            DrawItem firstPlace = firstPlaces.stream()
                    .filter(item -> item.getGroupNum() == winner.getKey())
                    .findFirst().orElseThrow();
            orderedBySeed.set(winner.getValue() - 1, firstPlace);
        }

        Map<Integer, List<Integer>> runnerSeedOptions = new java.util.HashMap<>();
        for (DrawItem secondPlace : secondPlaces) {
            int winnerSeed = groupToWinnerSeed.get(secondPlace.getGroupNum());
            int winnerHalf = seedToHalf.get(winnerSeed);
            List<Integer> seedOptions = new ArrayList<>();
            for (int seed = groupCount + 1; seed <= numEntries; seed++) {
                if (seedToHalf.get(seed) == winnerHalf) {
                    continue;
                }
                Integer opponentGroup = winnerSeedToGroup.get(seedToOpponent.get(seed));
                if (numEntries > 2 && opponentGroup != null &&
                        secondPlace.getGroupNum() == opponentGroup) {
                    continue;
                }
                seedOptions.add(seed);
            }
            seedOptions.sort(Comparator
                    .comparing((Integer seed) -> !winnerSeedToGroup.containsKey(seedToOpponent.get(seed)))
                    .thenComparingInt(Integer::intValue));
            runnerSeedOptions.put(secondPlace.getGroupNum(), seedOptions);
        }

        List<Integer> runnerGroups = new ArrayList<>(runnerSeedOptions.keySet());
        runnerGroups.sort(Comparator.comparingInt(group -> runnerSeedOptions.get(group).size()));
        Map<Integer, Integer> groupToRunnerSeed = new java.util.HashMap<>();
        if (!assignRunnerSeeds(0, runnerGroups, runnerSeedOptions, new java.util.HashSet<>(), groupToRunnerSeed)) {
            sortByRoundRobinPlace(drawItems);
            return;
        }

        for (DrawItem secondPlace : secondPlaces) {
            int seed = groupToRunnerSeed.get(secondPlace.getGroupNum());
            orderedBySeed.set(seed - 1, secondPlace);
        }

        drawItems.clear();
        drawItems.addAll(orderedBySeed);
    }

    private static boolean assignRunnerSeeds(int groupIndex,
                                             List<Integer> runnerGroups,
                                             Map<Integer, List<Integer>> seedOptions,
                                             Set<Integer> usedSeeds,
                                             Map<Integer, Integer> groupToRunnerSeed) {
        if (groupIndex == runnerGroups.size()) {
            return true;
        }
        int group = runnerGroups.get(groupIndex);
        for (int seed : seedOptions.get(group)) {
            if (usedSeeds.add(seed)) {
                groupToRunnerSeed.put(group, seed);
                if (assignRunnerSeeds(groupIndex + 1, runnerGroups, seedOptions, usedSeeds, groupToRunnerSeed)) {
                    return true;
                }
                groupToRunnerSeed.remove(group);
                usedSeeds.remove(seed);
            }
        }
        return false;
    }

    private static void sortByRoundRobinPlace(List<DrawItem> drawItems) {
        drawItems.sort(Comparator.comparing(DrawItem::getPlaceInGroup)
                .thenComparing(DrawItem::getGroupNum));
    }

    /**
     * @param rrDrawItems
     * @param rrEventEntries
     * @param tournamentEvent
     * @param entryIdToPlayerDrawInfo
     * @return
     */
    public static List<TournamentEventEntry> generateSEEventEntriesFromDraws(List<DrawItem> rrDrawItems,
                                                                             List<TournamentEventEntry> rrEventEntries,
                                                                             TournamentEvent tournamentEvent,
                                                                             Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        List<TournamentEventEntry> seEventEntries = new ArrayList<>();
        int playersToAdvance = tournamentEvent.getPlayersToAdvance();
        boolean doubles = tournamentEvent.isDoubles();
        List<DrawItem> advancingDrawItems = new ArrayList<>();
        for (DrawItem rrDrawItem : rrDrawItems) {
            if (rrDrawItem.getPlaceInGroup() <= playersToAdvance) {
                advancingDrawItems.add(rrDrawItem);
            }
        }
        orderAdvancingDrawItems(advancingDrawItems);
        for (DrawItem rrDrawItem : advancingDrawItems) {
            String playerId = rrDrawItem.getPlayerId();
            if (!doubles) {
                TournamentEventEntry eventEntry = findEventEntry(playerId, rrEventEntries, entryIdToPlayerDrawInfo);
                if (eventEntry != null) {
                    seEventEntries.add(eventEntry);
                }
            } else {
                // find both player entries
                TournamentEventEntry[] eventEntries = findDoublesEventEntries(playerId, rrEventEntries, entryIdToPlayerDrawInfo);
                for (TournamentEventEntry eventEntry : eventEntries) {
                    if (eventEntry != null) {
                        seEventEntries.add(eventEntry);
                    }
                }
            }
        }

        return seEventEntries;
    }

    /**
     * @param playerId
     * @param rrEventEntries
     * @param entryIdToPlayerDrawInfo
     * @return
     */
    private static TournamentEventEntry findEventEntry(String playerId,
                                                       List<TournamentEventEntry> rrEventEntries,
                                                       Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        for (Map.Entry<Long, PlayerDrawInfo> playerDrawInfoEntry : entryIdToPlayerDrawInfo.entrySet()) {
            PlayerDrawInfo playerDrawInfo = playerDrawInfoEntry.getValue();
            if (playerDrawInfo.getProfileId().equals(playerId)) {
                Long entryId = playerDrawInfoEntry.getKey();
                for (TournamentEventEntry rrEventEntry : rrEventEntries) {
                    if (rrEventEntry.getTournamentEntryFk() == entryId) {
                        return rrEventEntry;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Doubles entry maker
     *
     * @param teamPlayerIds
     * @param rrEventEntries
     * @param entryIdToPlayerDrawInfo
     * @return
     */
    private static TournamentEventEntry[] findDoublesEventEntries(String teamPlayerIds,
                                                                  List<TournamentEventEntry> rrEventEntries,
                                                                  Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        String[] playerIds = teamPlayerIds.split(";");
        TournamentEventEntry[] tournamentEventEntries = new TournamentEventEntry[playerIds.length];
        for (int i = 0; i < playerIds.length; i++) {
            String playerId = playerIds[i];
            for (Map.Entry<Long, PlayerDrawInfo> playerDrawInfoEntry : entryIdToPlayerDrawInfo.entrySet()) {
                PlayerDrawInfo playerDrawInfo = playerDrawInfoEntry.getValue();
                if (playerDrawInfo.getProfileId().equals(playerId)) {
                    Long entryId = playerDrawInfoEntry.getKey();
                    for (TournamentEventEntry rrEventEntry : rrEventEntries) {
                        if (rrEventEntry.getTournamentEntryFk() == entryId) {
                            tournamentEventEntries[i] = rrEventEntry;
                        }
                    }
                }
            }
        }

        return tournamentEventEntries;
    }

    /**
     * Fill RR group number from which players came from
     *
     * @param rrDrawItems
     * @param entryIdToPlayerDrawInfo
     * @param playersToAdvance
     * @param doubles
     */
    public static void fillRRGroupNumberForSEPlayers(List<DrawItem> rrDrawItems,
                                                     Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo,
                                                     int playersToAdvance,
                                                     boolean doubles) {
        for (DrawItem rrDrawItem : rrDrawItems) {
            if (rrDrawItem.getPlaceInGroup() <= playersToAdvance) {
                String playerId = rrDrawItem.getPlayerId();
                if (!doubles) {
                    PlayerDrawInfo playerDrawInfo = findPlayerDrawInfo(playerId, entryIdToPlayerDrawInfo);
                    if (playerDrawInfo != null) {
                        playerDrawInfo.setRRGroupNum(rrDrawItem.getGroupNum());
                        playerDrawInfo.setRRGroupPlace(rrDrawItem.getPlaceInGroup());
                    }
                } else {
                    PlayerDrawInfo [] playerDrawInfoArray = findDoublesTeamDrawInfo(playerId, entryIdToPlayerDrawInfo);
                    for (PlayerDrawInfo playerDrawInfo : playerDrawInfoArray) {
                        if (playerDrawInfo != null) {
                            playerDrawInfo.setRRGroupNum(rrDrawItem.getGroupNum());
                            playerDrawInfo.setRRGroupPlace(rrDrawItem.getPlaceInGroup());
                        }
                    }
                }
            }
        }
    }

    /**
     * finds player draw info
     *
     * @param playerId
     * @param entryIdToPlayerDrawInfo
     * @return
     */
    private static PlayerDrawInfo findPlayerDrawInfo(String playerId,
                                                     Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        PlayerDrawInfo retPlayerDrawInfo = null;
        Collection<PlayerDrawInfo> playerDrawInfos = entryIdToPlayerDrawInfo.values();
        for (PlayerDrawInfo playerDrawInfo : playerDrawInfos) {
            if (playerDrawInfo.getProfileId().equals(playerId)) {
                retPlayerDrawInfo = playerDrawInfo;
                break;
            }
        }

        return retPlayerDrawInfo;
    }

    /**
     * Finds player draw infos for each doubles team member
     * @param teamPlayerIds
     * @param entryIdToPlayerDrawInfo
     * @return
     */
    private static PlayerDrawInfo[] findDoublesTeamDrawInfo(String teamPlayerIds,
                                                            Map<Long, PlayerDrawInfo> entryIdToPlayerDrawInfo) {
        String[] playerIds = teamPlayerIds.split(";");
        PlayerDrawInfo[] playerDrawInfos = new PlayerDrawInfo[playerIds.length];
        for (int i = 0; i < playerIds.length; i++) {
            String playerId = playerIds[i];
            for (PlayerDrawInfo playerDrawInfo : entryIdToPlayerDrawInfo.values()) {
                if (playerDrawInfo.getProfileId().equals(playerId)) {
                    playerDrawInfos[i] = playerDrawInfo;
                    break;
                }
            }
        }

        return playerDrawInfos;
    }
}

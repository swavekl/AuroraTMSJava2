package com.auroratms.tournamententry;

import com.auroratms.club.ClubEntity;
import com.auroratms.club.ClubService;
import com.auroratms.event.AgeRestrictionType;
import com.auroratms.event.GenderRestriction;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.profile.*;
import com.auroratms.paymentrefund.CartSession;
import com.auroratms.paymentrefund.CartSessionService;
import com.auroratms.paymentrefund.PaymentRefundFor;
import com.auroratms.tournament.EligibilityRestriction;
import com.auroratms.tournament.Tournament;
import com.auroratms.tournament.TournamentService;
import com.auroratms.tournamentevententry.EventEntryStatus;
import com.auroratms.tournamentevententry.TournamentEventEntry;
import com.auroratms.tournamentevententry.TournamentEventEntryService;
import com.auroratms.tournamentevententry.doubles.DoublesPair;
import com.auroratms.tournamentevententry.doubles.DoublesService;
import com.auroratms.tournamentevententry.policy.*;
import com.auroratms.usatt.UsattDataService;
import com.auroratms.usatt.UsattPlayerRecord;
import com.auroratms.usatt.UsattPlayerRecordRepository;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@Transactional(readOnly = true, timeout = 120)
public class TournamentEntryInfoService {

    private final TournamentEntryService tournamentEntryService;

    private final TournamentEventEntryService tournamentEventEntryService;

    private final UserProfileExtService userProfileExtService;

    private final UserProfileService userProfileService;

    private final UsattDataService usattDataService;
    private final ClubService clubService;
    private final TournamentEventEntityService tournamentEventEntityService;
    private final TournamentService tournamentService;
    private final DoublesService doublesService;
    private final CartSessionService cartSessionService;
//    private final UserProfileExtRepairService userProfileExtRepairService;

    public TournamentEntryInfoService(TournamentEntryService tournamentEntryService,
                                      TournamentEventEntryService tournamentEventEntryService,
                                      UserProfileExtService userProfileExtService,
                                      UsattDataService usattDataService,
                                      UserProfileService userProfileService,
                                      ClubService clubService,
                                      TournamentEventEntityService tournamentEventEntityService,
                                      TournamentService tournamentService,
                                      DoublesService doublesService,
                                      CartSessionService cartSessionService) {
//                                      UserProfileExtRepairService userProfileExtRepairService) {
        this.tournamentEntryService = tournamentEntryService;
        this.tournamentEventEntryService = tournamentEventEntryService;
        this.userProfileExtService = userProfileExtService;
        this.usattDataService = usattDataService;
        this.userProfileService = userProfileService;
        this.clubService = clubService;
        this.tournamentEventEntityService = tournamentEventEntityService;
        this.tournamentService = tournamentService;
        this.doublesService = doublesService;
        this.cartSessionService = cartSessionService;
//        this.userProfileExtRepairService = userProfileExtRepairService;
    }

    /**
     * Gets all tournament entry infos for a given tournament
     * @param tournamentId
     * @return
     */
    public List<TournamentEntryInfo> getAllEntryInfosForTournament(long tournamentId) {
        return getAllEntryInfosForTournament(tournamentId, false);
    }

    public List<TournamentEntryInfo> getAllEntryInfosForTournament(long tournamentId, boolean includeDoublesPartners) {
        // get all entries for this tournament
        long start = System.currentTimeMillis();
        List<TournamentEntry> tournamentEntries = tournamentEntryService.listForTournament(tournamentId);
        long end = System.currentTimeMillis();
        long duration = end - start;
        log.info("Listing tournament entries took " + duration + " ms");
        start = end;
        List<TournamentEntryInfo> tournamentEntryInfos = new ArrayList<>(tournamentEntries.size());

        // make these maps for efficient joining in memory - we may have to do it in database if it is too slow
        Map<String, TournamentEntryInfo> mapProfileIdToInfo = new HashMap<>();
        Map<Long, TournamentEntryInfo> mapEntryIdToInfo = new HashMap<>();
        // translate partially into infos
        for (TournamentEntry tournamentEntry : tournamentEntries) {
            TournamentEntryInfo info = new TournamentEntryInfo();
            info.setEntryId(tournamentEntry.getId());
            info.setProfileId(tournamentEntry.getProfileId());
            info.setEligibilityRating(tournamentEntry.getEligibilityRating());
            info.setSeedRating(tournamentEntry.getSeedRating());
            tournamentEntryInfos.add(info);

            // collect for efficient matching below
            mapProfileIdToInfo.put(tournamentEntry.getProfileId(), info);
            mapEntryIdToInfo.put(tournamentEntry.getId(), info);
        }
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("mapProfileIdToInfo size " + mapProfileIdToInfo.size() + " building took " + duration);
        // get player names by profile id
        // first find all member ids so we can pull up player records with first and last name
        Set<String> profileIdsSet = mapProfileIdToInfo.keySet();
        List<String> profileIds = new ArrayList<>(profileIdsSet);

        // collect membership ids
        Map<String, UserProfileExt> userProfileExtMap = userProfileExtService.findByProfileIds(profileIds);
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("reading userProfileExtMap size " + mapProfileIdToInfo.size() + " building took " + duration);

        List<Long> membershipIds = new ArrayList<>(profileIdsSet.size());
        Map<Long, String> clubInfoMap = new HashMap<>();
        Map<Long, String> reverseMapMembershipIdToProfileId = new HashMap<>();
        for (Map.Entry<String, UserProfileExt> entry : userProfileExtMap.entrySet()) {
            UserProfileExt userProfileExt = entry.getValue();
            membershipIds.add(userProfileExt.getMembershipId());
            reverseMapMembershipIdToProfileId.put(userProfileExt.getMembershipId(), userProfileExt.getProfileId());
            if (userProfileExt.getClubFk() != null) {
                clubInfoMap.put(userProfileExt.getClubFk(), "");
            }
        }

        // get club infos
        List<Long> clubIds = new ArrayList<>(clubInfoMap.keySet());
        List<ClubEntity> clubList = clubService.findAllByIdIn(clubIds);
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("reading clubList size " + clubList.size() + " building took " + duration);
        for (ClubEntity clubEntity : clubList) {
            clubInfoMap.put(clubEntity.getId(), clubEntity.getClubName());
        }

        // pull player records for first and last name
        List<UsattPlayerRecord> playerRecords = usattDataService.findAllByMembershipIdIn(membershipIds);
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("Reading " + membershipIds.size() + " playerRecords by membership id resulted in playerRecords of size " + playerRecords.size() + " building took " + duration);
        Set<String> missingStateProfileIdsSet = new HashSet<>();
        for (UsattPlayerRecord playerRecord : playerRecords) {
            Long membershipId = playerRecord.getMembershipId();
            String profileId = reverseMapMembershipIdToProfileId.get(membershipId);
            if (profileId != null) {
                TournamentEntryInfo tournamentEntryInfo = mapProfileIdToInfo.get(profileId);
                if (tournamentEntryInfo != null) {
                    tournamentEntryInfo.setFirstName(playerRecord.getFirstName());
                    tournamentEntryInfo.setLastName(playerRecord.getLastName());
                    tournamentEntryInfo.setGender(playerRecord.getGender() != null ? playerRecord.getGender() : "M");
                    // fill club name
                    UserProfileExt userProfileExt = userProfileExtMap.get(profileId);
                    if (userProfileExt != null && userProfileExt.getClubFk() != null) {
                        String clubName = clubInfoMap.get(userProfileExt.getClubFk());
                        tournamentEntryInfo.setClubName(clubName);
                    }
                    // fill state
                    if (StringUtils.isNotEmpty(playerRecord.getState())) {
                        tournamentEntryInfo.setState(playerRecord.getState());
                    } else {
                        missingStateProfileIdsSet.add(profileId);
                    }
                }
            } else {
                System.out.println("didn't find profile id for membership " + membershipId);
            }
        }

        if (profileIdsSet.size() != playerRecords.size()) {

            int repairedAttempts = 0;

            Set<String> foundProfileIds = userProfileExtMap.keySet();
            List<String> missingProfileIds = new ArrayList<>(CollectionUtils.removeAll(profileIdsSet, foundProfileIds));
            Collection<UserProfile> userProfiles = userProfileService.listByProfileIds(missingProfileIds);
            end = System.currentTimeMillis();
            duration = end - start;
            start = end;
            log.info("Listing " + missingProfileIds.size() + " missing profiles resulted in userProfiles of size " + userProfiles.size() + " building took " + duration);

            // Build distinct last names (no lowercasing needed if the repository uses IgnoreCase)
            Set<String> lastNames = userProfiles.stream()
                    .map(UserProfile::getLastName)
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toSet());

            List<UsattPlayerRecordRepository.RatingProjection> usattPlayerRecordsByLastName =
                    usattDataService.findByLastNameInIgnoreCase(lastNames);

            end = System.currentTimeMillis();
            duration = end - start;
            start = end;
            log.info("Listing " + lastNames.size() + " USATT ratings by last name resulted in " + usattPlayerRecordsByLastName.size() + " and took " + duration);

            // Build a fast lookup map: "last, first" -> rating
            // If duplicates exist, we keep the highest rating (change rule if you prefer a different tie-breaker).
            Map<String, Integer> ratingByNameKey = new HashMap<>(Math.max(16, usattPlayerRecordsByLastName.size() * 2));
            for (UsattPlayerRecordRepository.RatingProjection r : usattPlayerRecordsByLastName) {
                String first = (r.getFirstName() == null) ? "" : r.getFirstName().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
                String last = (r.getLastName() == null) ? "" : r.getLastName().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
                if (first.isEmpty() || last.isEmpty()) {
                    continue;
                }
                String key = last + ", " + first;
                ratingByNameKey.merge(key, r.getTournamentRating(), Math::max);
            }

            int matchedRatings = 0;
            for (UserProfile userProfile : userProfiles) {
                TournamentEntryInfo tournamentEntryInfo = mapProfileIdToInfo.get(userProfile.getUserId());
                if (tournamentEntryInfo != null) {
                    tournamentEntryInfo.setFirstName(userProfile.getFirstName());
                    tournamentEntryInfo.setLastName(userProfile.getLastName());
                    tournamentEntryInfo.setGender(userProfile.getGender());

                    String first = (userProfile.getFirstName() == null) ? "" : userProfile.getFirstName().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
                    String last = (userProfile.getLastName() == null) ? "" : userProfile.getLastName().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
                    if (!first.isEmpty() && !last.isEmpty()) {
                        Integer rating = ratingByNameKey.get(last + ", " + first);
                        if (rating != null) {
                            matchedRatings++;
                            tournamentEntryInfo.setSeedRating(rating);
                            tournamentEntryInfo.setEligibilityRating(rating);
                        }
                    }
                }
            }
            log.info("Matched USATT ratings for {} out of {} missing profiles", matchedRatings, userProfiles.size());

            end = System.currentTimeMillis();
            duration = end - start;
            start = end;
            log.info("Filling up seed and eligibility ratings of " + userProfiles.size() + " players from USATT records by first and last name took " + duration);

//            for (UserProfile userProfile : userProfiles) {
//                try {
//                    userProfileExtRepairService.repairFromUserProfileIfMissing(userProfile);
//                    repairedAttempts++;
//                } catch (Exception e) {
//                    log.warn("UserProfileExt repair failed for profileId={}", userProfile.getUserId(), e);
//                }
//            }
//            log.info("Attempted UserProfileExt repairs for {} missing profiles", repairedAttempts);
        }

        // fill missing states
        List<String> missingProfileIds2 = new ArrayList<>(missingStateProfileIdsSet);
        Collection<UserProfile> userProfilesWithState = userProfileService.listByProfileIds(missingProfileIds2);
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("Listing profiles of " + missingProfileIds2.size() + " players with missing state took " + duration);
        for (UserProfile userProfile : userProfilesWithState) {
            TournamentEntryInfo tournamentEntryInfo = mapProfileIdToInfo.get(userProfile.getUserId());
            if (tournamentEntryInfo != null) {
                if (StringUtils.isNotEmpty(userProfile.getState())) {
                    tournamentEntryInfo.setState(userProfile.getState());
                }
            }
        }

        // get entered event ids
        List<TournamentEventEntry> tournamentEventEntries = tournamentEventEntryService.listAllForTournament(tournamentId);
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("Listing " + tournamentEventEntries.size() + " tournament event entries took " + duration);
        for (TournamentEventEntry tournamentEventEntry : tournamentEventEntries) {
            Long entryId = tournamentEventEntry.getTournamentEntryFk();
            TournamentEntryInfo tournamentEntryInfo = mapEntryIdToInfo.get(entryId);
            if (tournamentEntryInfo != null) {
                List<Long> eventIds = tournamentEntryInfo.getEventIds();
                if (eventIds == null) {
                    eventIds = new ArrayList<>();
                    tournamentEntryInfo.setEventIds(eventIds);
                }
                eventIds.add(tournamentEventEntry.getTournamentEventFk());
            }
        }
        if (includeDoublesPartners) {
            populateDoublesPartnerStatuses(tournamentId, tournamentEventEntries, mapEntryIdToInfo, mapProfileIdToInfo);
        }
        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("Getting event ids took " + duration);

//        tournamentEntryInfos.sort(
//                Comparator.comparing(TournamentEntryInfo::getLastName).thenComparing(TournamentEntryInfo::getFirstName)
//        );

        end = System.currentTimeMillis();
        duration = end - start;
        start = end;
        log.info("Sorting tournamentEntryInfos took " + duration);
        return tournamentEntryInfos;
    }

    private void populateDoublesPartnerStatuses(long tournamentId,
                                                List<TournamentEventEntry> eventEntries,
                                                Map<Long, TournamentEntryInfo> entryIdToInfo,
                                                Map<String, TournamentEntryInfo> profileIdToInfo) {
        Collection<TournamentEvent> doublesEvents = tournamentEventEntityService.listDoublesEvents(tournamentId);
        if (doublesEvents == null || doublesEvents.isEmpty()) {
            return;
        }
        Set<Long> doublesEventIds = doublesEvents.stream()
                .map(TournamentEvent::getId)
                .collect(Collectors.toSet());

        Map<Long, TournamentEventEntry> eventEntryIdToEntry = new HashMap<>(eventEntries.size());
        for (TournamentEventEntry eventEntry : eventEntries) {
            eventEntryIdToEntry.put(eventEntry.getId(), eventEntry);
        }

        Set<Long> confirmedEventEntryIds = new HashSet<>();
        for (TournamentEvent doublesEvent : doublesEvents) {
            long eventId = doublesEvent.getId();
            List<DoublesPair> pairs = doublesService.findDoublesPairsForEvent(eventId);
            for (DoublesPair pair : pairs) {
                TournamentEventEntry playerAEventEntry = eventEntryIdToEntry.get(pair.getPlayerAEventEntryFk());
                TournamentEventEntry playerBEventEntry = eventEntryIdToEntry.get(pair.getPlayerBEventEntryFk());
                if (playerAEventEntry == null || playerBEventEntry == null ||
                        playerAEventEntry.getTournamentEventFk() != eventId ||
                        playerBEventEntry.getTournamentEventFk() != eventId) {
                    continue;
                }

                TournamentEntryInfo playerAInfo = entryIdToInfo.get(playerAEventEntry.getTournamentEntryFk());
                TournamentEntryInfo playerBInfo = entryIdToInfo.get(playerBEventEntry.getTournamentEntryFk());
                if (playerAInfo != null && playerBInfo != null) {
                    addDoublesPartnerStatus(playerAInfo, playerBInfo.getProfileId(), formatPlayerName(playerBInfo), eventId,
                            TournamentEntryInfo.DoublesPartnerInfo.Status.CONFIRMED);
                    addDoublesPartnerStatus(playerBInfo, playerAInfo.getProfileId(), formatPlayerName(playerAInfo), eventId,
                            TournamentEntryInfo.DoublesPartnerInfo.Status.CONFIRMED);
                    confirmedEventEntryIds.add(playerAEventEntry.getId());
                    confirmedEventEntryIds.add(playerBEventEntry.getId());
                }
            }
        }

        Set<String> missingRequestedPartnerProfileIds = new HashSet<>();
        for (TournamentEventEntry eventEntry : eventEntries) {
            String requestedPartnerProfileId = eventEntry.getDoublesPartnerProfileId();
            if (!doublesEventIds.contains(eventEntry.getTournamentEventFk()) ||
                    requestedPartnerProfileId == null || confirmedEventEntryIds.contains(eventEntry.getId())) {
                continue;
            }
            TournamentEntryInfo playerInfo = entryIdToInfo.get(eventEntry.getTournamentEntryFk());
            TournamentEntryInfo partnerInfo = profileIdToInfo.get(requestedPartnerProfileId);
            if (playerInfo != null) {
                if (partnerInfo == null) {
                    missingRequestedPartnerProfileIds.add(requestedPartnerProfileId);
                } else {
                    addDoublesPartnerStatus(playerInfo, partnerInfo.getProfileId(), formatPlayerName(partnerInfo),
                            eventEntry.getTournamentEventFk(),
                        TournamentEntryInfo.DoublesPartnerInfo.Status.REQUESTED);
                }
            }
        }

        if (!missingRequestedPartnerProfileIds.isEmpty()) {
            Map<String, String> requestedPartnerNames = new HashMap<>();
            Collection<UserProfile> requestedPartnerProfiles = userProfileService.listByProfileIds(
                    new ArrayList<>(missingRequestedPartnerProfileIds));
            for (UserProfile requestedPartnerProfile : requestedPartnerProfiles) {
                String lastName = requestedPartnerProfile.getLastName() != null ? requestedPartnerProfile.getLastName() : "";
                String firstName = requestedPartnerProfile.getFirstName() != null ? requestedPartnerProfile.getFirstName() : "";
                String name = lastName.isEmpty() ? firstName : firstName.isEmpty() ? lastName : lastName + ", " + firstName;
                requestedPartnerNames.put(requestedPartnerProfile.getUserId(), name.isEmpty() ? "Unknown partner" : name);
            }
            for (TournamentEventEntry eventEntry : eventEntries) {
                String requestedPartnerProfileId = eventEntry.getDoublesPartnerProfileId();
                if (doublesEventIds.contains(eventEntry.getTournamentEventFk()) && requestedPartnerProfileId != null &&
                        !confirmedEventEntryIds.contains(eventEntry.getId()) &&
                        missingRequestedPartnerProfileIds.contains(requestedPartnerProfileId)) {
                    TournamentEntryInfo playerInfo = entryIdToInfo.get(eventEntry.getTournamentEntryFk());
                    if (playerInfo != null) {
                        addDoublesPartnerStatus(playerInfo, requestedPartnerProfileId,
                                requestedPartnerNames.get(requestedPartnerProfileId), eventEntry.getTournamentEventFk(),
                                TournamentEntryInfo.DoublesPartnerInfo.Status.REQUESTED);
                    }
                }
            }
        }
    }

    private void addDoublesPartnerStatus(TournamentEntryInfo playerInfo,
                                         String partnerProfileId,
                                         String partnerName,
                                         long eventId,
                                         TournamentEntryInfo.DoublesPartnerInfo.Status status) {
        List<TournamentEntryInfo.DoublesPartnerInfo> partnerStatuses = playerInfo.getDoublesPartnerStatuses();
        if (partnerStatuses == null) {
            partnerStatuses = new ArrayList<>();
            playerInfo.setDoublesPartnerStatuses(partnerStatuses);
        }
        boolean alreadyAdded = partnerStatuses.stream().anyMatch(existing ->
                existing.getEventId() == eventId &&
                        Objects.equals(existing.getPartnerProfileId(), partnerProfileId));
        if (!alreadyAdded) {
            TournamentEntryInfo.DoublesPartnerInfo partnerStatus = new TournamentEntryInfo.DoublesPartnerInfo();
            partnerStatus.setEventId(eventId);
            partnerStatus.setPartnerProfileId(partnerProfileId);
            partnerStatus.setPartnerName(partnerName);
            partnerStatus.setStatus(status);
            partnerStatuses.add(partnerStatus);
        }
    }

    private String formatPlayerName(TournamentEntryInfo entryInfo) {
        String lastName = entryInfo.getLastName() != null ? entryInfo.getLastName() : "";
        String firstName = entryInfo.getFirstName() != null ? entryInfo.getFirstName() : "";
        if (lastName.isEmpty()) {
            return firstName;
        }
        return firstName.isEmpty() ? lastName : lastName + ", " + firstName;
    }

    /**
     * Gets entry infos for players who qualify for this specific event in this event's tournament
     * @param eventId
     * @return
     */
    public List<TournamentEntryInfo> getEntryInfosForReplacementInEvent(Long eventId) {
        log.info("in getEntryInfosForReplacementInEvent");
        final TournamentEvent tournamentEvent = tournamentEventEntityService.get(eventId);
        final Tournament tournament = tournamentService.getByKey(tournamentEvent.getTournamentFk());
        List<TournamentEventEntry> tournamentEventEntries = tournamentEventEntryService.listAllForEvent(eventId);
        log.info("Found " + tournamentEventEntries.size() + " event entries");
        List<Long> entryIds = tournamentEventEntries.stream()
                .filter(tournamentEventEntry -> tournamentEventEntry.getStatus() == EventEntryStatus.ENTERED)
                .map(TournamentEventEntry::getTournamentEntryFk)
                .collect(Collectors.toList());
        List<TournamentEntry> allTournamentEntries = tournamentEntryService.listForTournament(tournamentEvent.getTournamentFk());
        log.info("Found " + allTournamentEntries.size() + " all tournament entries");
        // filter out those already in the event
        List<TournamentEntry> otherTournamentEntries = allTournamentEntries.stream().filter(tournamentEntry ->
            !entryIds.contains(tournamentEntry.getId())
        ).collect(Collectors.toList());
        log.info ("remaining " + otherTournamentEntries.size() + " other entries after removing those already in the event");

        if (tournamentEvent.getMinPlayerRating() > 0 || tournamentEvent.getMaxPlayerRating() > 0) {
            otherTournamentEntries = otherTournamentEntries.stream().filter(tournamentEntry ->
                            !RatingRestrictionEventPolicy.isEntryDenied(tournamentEntry.getEligibilityRating(), tournamentEvent))
                    .collect(Collectors.toList());
        }
        log.info ("Remaining entries after rating restriction " + otherTournamentEntries.size());
        long start = System.currentTimeMillis();
        // get profile ids of all remaining players
        List<String> profileIds = otherTournamentEntries.stream().map(TournamentEntry::getProfileId)
                .collect(Collectors.toList());

        // get full user profiles - this is slow
        // TODO - make it faster
        Collection<UserProfile> userProfiles = userProfileService.listByProfileIds(profileIds);
        long duration = System.currentTimeMillis() - start;
        log.info("Reading user profiles took " + duration + " ms");
        log.info ("Got " + userProfiles.size() + " user profiles");

        if (tournamentEvent.getGenderRestriction() != GenderRestriction.NONE ||
                tournamentEvent.getAgeRestrictionType() != AgeRestrictionType.NONE ||
                tournamentEvent.getEligibilityRestriction() != EligibilityRestriction.OPEN) {
            // filter them by gender
            if (tournamentEvent.getGenderRestriction() != GenderRestriction.NONE) {
                userProfiles = userProfiles.stream().filter(
                                userProfile -> !GenderRestrictedEventPolicy.isEntryDenied(
                                        userProfile.getGender(), tournamentEvent))
                        .collect(Collectors.toList());
                log.info("User profiles after gender filtering " + userProfiles.size());
            }

            if (tournamentEvent.getEligibilityRestriction() != EligibilityRestriction.OPEN) {
                String tournamentState = tournament.getState();
                String tournamentCountry = "US";  // TODO get it from address
                userProfiles = userProfiles.stream().filter(
                                userProfile -> !ClosedOpenRestrictionEventPolicy.isEntryDenied(
                                        tournamentState, userProfile.getState(),
                                        tournamentCountry, userProfile.getCountryCode(),
                                        tournamentEvent))
                        .collect(Collectors.toList());
                log.info("User profiles after eligibility filtering " + userProfiles.size());
            }

            if (tournamentEvent.getAgeRestrictionType() != AgeRestrictionType.NONE) {
                Date tournamentStartDate = tournament.getStartDate();
                userProfiles = userProfiles.stream().filter(
                                userProfile -> !AgeRestrictionEventPolicy.isEntryDenied(
                                        tournamentStartDate, userProfile.getDateOfBirth(), tournamentEvent))
                        .collect(Collectors.toList());
                log.info("User profiles after age restriction filtering " + userProfiles.size());
            }

            List<String> eligibleProfileIds = userProfiles.stream().map(UserProfile::getUserId).collect(Collectors.toList());
            otherTournamentEntries = otherTournamentEntries.stream().filter(
                    tournamentEntry -> eligibleProfileIds.contains(tournamentEntry.getProfileId())
            ).collect(Collectors.toList());
        }
        log.info ("otherTournamentEntries after all filtering " + otherTournamentEntries.size());

        // convert to entry infos
        List<TournamentEntryInfo> tournamentEntryInfos = new ArrayList<>(otherTournamentEntries.size());
        for (TournamentEntry tournamentEntry : otherTournamentEntries) {
            Optional<UserProfile> result = userProfiles.stream().filter(
                    userProfile -> userProfile.getUserId().equals(tournamentEntry.getProfileId()))
                    .findFirst();
            if (result.isPresent()) {
                UserProfile userProfile = result.get();

                TournamentEntryInfo tournamentEntryInfo = new TournamentEntryInfo();
                tournamentEntryInfo.setEntryId(tournamentEntry.getId());
                tournamentEntryInfo.setProfileId(tournamentEntry.getProfileId());
                tournamentEntryInfo.setEligibilityRating(tournamentEntry.getEligibilityRating());
                tournamentEntryInfo.setSeedRating(tournamentEntry.getSeedRating());

                tournamentEntryInfo.setFirstName(userProfile.getFirstName());
                tournamentEntryInfo.setLastName(userProfile.getLastName());
                tournamentEntryInfo.setGender(userProfile.getGender());
                tournamentEntryInfo.setState(userProfile.getState());
                tournamentEntryInfos.add(tournamentEntryInfo);
            }
        }
        log.info ("tournamentEntryInfos " + tournamentEntryInfos.size());

        return tournamentEntryInfos;
    }

    /**
     * Gets entry infos for just one event
     * @param eventId
     * @return
     */
    public List<TournamentEntryInfo> getDoublesEntryInfosForEvent(Long eventId) {
        // get all entries into this event
        List<TournamentEventEntry> eventEntryList = tournamentEventEntryService.listAllForEvent(eventId);
        List<TournamentEntryInfo> tournamentEntryInfos = convertToTournamentEntryInfos(eventEntryList);
        // set the events array to just this event
        List<Long> eventIds = new ArrayList<>(1);
        eventIds.add(eventId);
        for (TournamentEntryInfo tournamentEntryInfo : tournamentEntryInfos) {
            tournamentEntryInfo.setEventIds(eventIds);
        }
        return tournamentEntryInfos;
    }

    /**
     * Gets all entries for players with entries on the waiting list in the specified tournament
     *
     * @param tournamentId id of tournament to search entries for
     * @return list of infos
     */
    public List<TournamentEntryInfo> getPlayerEntriesWithWaitingListEntries(Long tournamentId) {
        List<TournamentEventEntry> playerEventEntries = tournamentEventEntryService.listByTournamentAndStatuses(
                tournamentId, Arrays.asList(EventEntryStatus.ENTERED_WAITING_LIST,
                        EventEntryStatus.PENDING_WAITING_LIST, EventEntryStatus.PENDING_CONFIRMATION));
        long pendingConfirmations = playerEventEntries.stream()
                .filter(eventEntry -> eventEntry.getStatus() == EventEntryStatus.PENDING_CONFIRMATION)
                .count();
        log.info("Waiting-list screen data for tournament {} includes {} event entries and {} pending confirmations",
                tournamentId, playerEventEntries.size(), pendingConfirmations);
        if (pendingConfirmations > 0) {
            List<String> pendingEventEntryIds = playerEventEntries.stream()
                    .filter(eventEntry -> eventEntry.getStatus() == EventEntryStatus.PENDING_CONFIRMATION)
                    .map(eventEntry -> eventEntry.getTournamentEventFk() + ":" + eventEntry.getId())
                    .toList();
            log.info("Waiting-list screen pending event IDs (eventId:eventEntryId): {}", pendingEventEntryIds);
        }
        // convert to infos
        List<TournamentEntryInfo> infos = convertToTournamentEntryInfos(playerEventEntries, true);

        List<Long> tournamentEntryIds = infos.stream().map(TournamentEntryInfo::getEntryId).toList();
        Map<Long, Integer> confirmedEventCounts = new HashMap<>();
        Map<Long, List<Long>> confirmedEventIds = new HashMap<>();
        for (TournamentEventEntry confirmedEntry : tournamentEventEntryService.listConfirmedEntriesForTournamentEntries(tournamentEntryIds)) {
            confirmedEventCounts.merge(confirmedEntry.getTournamentEntryFk(), 1, Integer::sum);
            confirmedEventIds.computeIfAbsent(confirmedEntry.getTournamentEntryFk(), id -> new ArrayList<>())
                    .add(confirmedEntry.getTournamentEventFk());
        }
        for (TournamentEntryInfo info : infos) {
            info.setConfirmedEventCount(confirmedEventCounts.getOrDefault(info.getEntryId(), 0));
            info.setEventIds(confirmedEventIds.getOrDefault(info.getEntryId(), List.of()));
        }

        Map<Long, TournamentEntryInfo> infosByEntryId = new HashMap<>();
        for (TournamentEntryInfo info : infos) {
            infosByEntryId.put(info.getEntryId(), info);
        }

        // populate event array with ids of events on which they wait
        for (TournamentEventEntry eventEntry : playerEventEntries) {
            long eventFk = eventEntry.getTournamentEventFk();
            long tournamentEntryFk = eventEntry.getTournamentEntryFk();
            TournamentEntryInfo info = infosByEntryId.get(tournamentEntryFk);
            if (info != null) {
                if (eventEntry.getStatus() == EventEntryStatus.ENTERED_WAITING_LIST ||
                        eventEntry.getStatus() == EventEntryStatus.PENDING_WAITING_LIST ||
                        eventEntry.getStatus() == EventEntryStatus.PENDING_CONFIRMATION) {
                    if (info.getEventEntries() == null) {
                        info.setEventEntries(new ArrayList<>());
                    }
                    TournamentEntryInfo.WaitingListEventEntryInfo entryInfo = new TournamentEntryInfo.WaitingListEventEntryInfo();
                    entryInfo.setEventEntryId(eventEntry.getId());
                    entryInfo.setEventId(eventFk);
                    entryInfo.setStatus(eventEntry.getStatus());
                    entryInfo.setDateEntered(eventEntry.getDateEntered());
                    if (eventEntry.getStatus() == EventEntryStatus.PENDING_CONFIRMATION) {
                        CartSession cartSession = cartSessionService.findSessionFor(
                                PaymentRefundFor.TOURNAMENT_ENTRY, tournamentEntryFk);
                        entryInfo.setPaymentDeadline(cartSessionService.getExpirationDate(cartSession));
                    }
                    info.getEventEntries().add(entryInfo);
                }
                    // separate waiting list entries from other entries
                    if (eventEntry.getStatus() == EventEntryStatus.ENTERED_WAITING_LIST ||
                        eventEntry.getStatus() == EventEntryStatus.PENDING_WAITING_LIST) {
                        List<Long> waitingListEventIds = info.getWaitingListEventIds();
                        if (waitingListEventIds == null) {
                            waitingListEventIds = new ArrayList<>();
                            info.setWaitingListEventIds(waitingListEventIds);
                        }
                        waitingListEventIds.add(eventFk);
                        // get the dates too so we can sort in the order in which they entered waiting list
                        List<Date> waitingListEnteredDates = info.getWaitingListEnteredDates();
                        if (waitingListEnteredDates == null) {
                            waitingListEnteredDates = new ArrayList<>();
                            info.setWaitingListEnteredDates(waitingListEnteredDates);
                        }
                        Date dateEntered = eventEntry.getDateEntered() != null ? eventEntry.getDateEntered() : new Date();
                        waitingListEnteredDates.add(dateEntered);
                    } else if (eventEntry.getStatus() == EventEntryStatus.PENDING_CONFIRMATION){
                        List<Long> pendingList = info.getPendingEventIds();
                        if (pendingList == null) {
                            pendingList = new ArrayList<>();
                            info.setPendingEventIds(pendingList);
                        }
                        pendingList.add(eventFk);
                    } else {
                        List<Long> eventIds = info.getEventIds();
                        if (eventIds == null) {
                            eventIds = new ArrayList<>();
                            info.setEventIds(eventIds);
                        }
                        eventIds.add(eventFk);
                    }
            }
        }

        infos.sort(Comparator.comparing(TournamentEntryInfo::getLastName)
                .thenComparing(TournamentEntryInfo::getFirstName));

        return infos;
    }

    /**
     * Converts event entry list into TournamentEntryInfos with player information and events they participate in
     * @param eventEntryList
     * @return
     */
    private List<TournamentEntryInfo> convertToTournamentEntryInfos(List<TournamentEventEntry> eventEntryList) {
        return convertToTournamentEntryInfos(eventEntryList, false);
    }

    private List<TournamentEntryInfo> convertToTournamentEntryInfos(List<TournamentEventEntry> eventEntryList,
                                                                     boolean includeMobilePhone) {
        List<TournamentEntryInfo> tournamentEntryInfos = new ArrayList<>(eventEntryList.size());
        // get unique tournament entry ids
        List<Long> tournamentEntryIds = new ArrayList<>(eventEntryList.size());
        for (TournamentEventEntry entry : eventEntryList) {
            if (!tournamentEntryIds.contains(entry.getTournamentEntryFk())) {
                tournamentEntryIds.add(entry.getTournamentEntryFk());
            }
        }

        // get all entries which contain profile ids
        List<TournamentEntry> tournamentEntries = tournamentEntryService.listEntries(tournamentEntryIds);
        // make these maps for efficient joining in memory - we may have to do it in database if it is too slow
        Map<String, TournamentEntryInfo> mapProfileIdToInfo = new HashMap<>();
        // translate partially into infos
        for (TournamentEntry tournamentEntry : tournamentEntries) {
            TournamentEntryInfo info = new TournamentEntryInfo();
            info.setEntryId(tournamentEntry.getId());
            info.setProfileId(tournamentEntry.getProfileId());
            info.setEligibilityRating(tournamentEntry.getEligibilityRating());
            info.setSeedRating(tournamentEntry.getSeedRating());
            tournamentEntryInfos.add(info);

            // collect for efficient matching below
            mapProfileIdToInfo.put(tournamentEntry.getProfileId(), info);
        }

        // get player profiles in one list
        Set<String> profileIdsSet = mapProfileIdToInfo.keySet();
        List<String> profileIds = new ArrayList<>(profileIdsSet);
        Collection<UserProfile> userProfiles = userProfileService.listByProfileIds(profileIds);

        for (UserProfile userProfile : userProfiles) {
            String profileId = userProfile.getUserId();
            TournamentEntryInfo tournamentEntryInfo = mapProfileIdToInfo.get(profileId);
            if (tournamentEntryInfo != null) {
                tournamentEntryInfo.setFirstName(userProfile.getFirstName());
                tournamentEntryInfo.setLastName(userProfile.getLastName());
                if (includeMobilePhone) {
                    tournamentEntryInfo.setMobilePhone(userProfile.getMobilePhone());
                }
            }
        }

        return tournamentEntryInfos;
    }
}

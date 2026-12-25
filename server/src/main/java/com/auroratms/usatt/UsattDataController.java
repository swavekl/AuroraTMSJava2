package com.auroratms.usatt;

import com.auroratms.justgo.ApiPlayerDto;
import com.auroratms.justgo.JustGoRatingsService;
import com.auroratms.justgo.UsattRatingsUpdateService;
import com.auroratms.ratingsprocessing.RatingsProcessorStatus;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("api")
@PreAuthorize("isAuthenticated()")
@Slf4j
public class UsattDataController {

    @Autowired
    private UsattDataService usattDataService;

    @Autowired
    private JustGoRatingsService justGoRatingsService;

    @Autowired
    private UsattRatingsUpdateService usattRatingsUpdateService;

    /**
     * search players
     * @param params
     * @param pageable
     * @return
     */
    @GetMapping("/usattplayers")
    public List<UsattPlayerRecord> listPlayers (@RequestParam Map<String,String> params, Pageable pageable) {
        if (params.containsKey("firstName") && params.containsKey("lastName")) {
            String firstName = params.get("firstName");
            String lastName = params.get("lastName");
            return this.usattDataService.findAllPlayersByNames(firstName, lastName, pageable);
        }
        return Collections.emptyList();
    }

    /**
     * find one player
     * @param params
     * @return
     */
    @GetMapping("/usattplayer")
    public UsattPlayerRecord getPlayer (@RequestParam Map<String,String> params) {
        if (params.containsKey("firstName") && params.containsKey("lastName")) {
            String firstName = params.get("firstName");
            String lastName = params.get("lastName");
            if (!this.usattDataService.existsPlayerByName(firstName, lastName)) {
                // possibly new member so
                ApiPlayerDto playerRecordByName = this.justGoRatingsService.findPlayerRecordByName(firstName, lastName);
                if (playerRecordByName != null) {
                    // get membership information by GUID
                    String memberGuid = playerRecordByName.getId();
                    ApiPlayerDto justGoPlayerRecord = StringUtils.isNotEmpty(memberGuid)
                            ? this.justGoRatingsService.findPlayerRecordByGUID(memberGuid) : null;
                    ApiPlayerDto recordToPersist = justGoPlayerRecord != null ? justGoPlayerRecord : playerRecordByName;
                    UsattPlayerRecord newUsattPlayerRecord = this.toUsattPlayerRecord(recordToPersist);
                    this.usattDataService.saveAllAndFlush(List.of(newUsattPlayerRecord));
                }
            }

            UsattPlayerRecord playerByNames = this.usattDataService.getPlayerByNames(firstName, lastName);
            if (playerByNames != null) {
                refreshPlayerFromRatingAndMembershipSources(playerByNames);
            }
            return playerByNames;
        } else if (params.containsKey("membershipId")) {
            String strMembershipId = params.get("membershipId");
            Long membershipId = Long.parseLong(strMembershipId);
            UsattPlayerRecord usattPlayerRecord = this.usattDataService.getPlayerByMembershipId(membershipId);
            if (usattPlayerRecord != null) {
                refreshPlayerFromRatingAndMembershipSources(usattPlayerRecord);
            }
            return usattPlayerRecord;
        } else {
            throw new RuntimeException("Player not found");
        }
    }

    private void refreshPlayerFromRatingAndMembershipSources(UsattPlayerRecord playerRecord) {
        boolean modified = false;
        String memberGuid = playerRecord.getMemberGuid();

        if (StringUtils.isBlank(memberGuid)) {
            try {
                ApiPlayerDto playerByMembershipId = justGoRatingsService.findPlayerRecordByMembershipId(playerRecord.getMembershipId());
                if (playerByMembershipId != null && StringUtils.isNotBlank(playerByMembershipId.getId())) {
                    memberGuid = playerByMembershipId.getId();
                    playerRecord.setMemberGuid(memberGuid);
                    modified = true;
                }
            } catch (Exception e) {
                log.warn("Unable to resolve JustGo member GUID for USATT ID {}", playerRecord.getMembershipId(), e);
            }
        }

        if (StringUtils.isNotBlank(memberGuid)) {
            try {
                ApiPlayerDto justGoPlayer = justGoRatingsService.findPlayerRecordByGUID(memberGuid);
                if (justGoPlayer != null) {
                    if (StringUtils.isBlank(playerRecord.getState()) && StringUtils.isNotBlank(justGoPlayer.getCounty())) {
                        playerRecord.setState(justGoPlayer.getCounty());
                        modified = true;
                    }
                    if (StringUtils.isNotBlank(justGoPlayer.getMembershipType()) &&
                            !StringUtils.equalsIgnoreCase(playerRecord.getMembershipType(), justGoPlayer.getMembershipType())) {
                        playerRecord.setMembershipType(justGoPlayer.getMembershipType());
                        modified = true;
                    }

                    Date justGoExpirationDate = parseJustGoExpirationDate(justGoPlayer.getMembershipExpirationDate());
                    Date laterExpirationDate = laterDate(playerRecord.getMembershipExpirationDate(), justGoExpirationDate);
                    if (!Objects.equals(playerRecord.getMembershipExpirationDate(), laterExpirationDate)) {
                        playerRecord.setMembershipExpirationDate(laterExpirationDate);
                        modified = true;
                    }
                }
            } catch (Exception e) {
                log.warn("Unable to refresh membership details from JustGo for USATT ID {}", playerRecord.getMembershipId(), e);
            }
        }

        if (!isSyntheticMembershipRecord(playerRecord)) {
            try {
                Integer currentTournamentRating = usattRatingsUpdateService.getCurrentTournamentRating(playerRecord.getMembershipId());
                if (currentTournamentRating != null && currentTournamentRating != playerRecord.getTournamentRating()) {
                    playerRecord.setTournamentRating(currentTournamentRating);
                    modified = true;
                }
            } catch (Exception e) {
                // Keep the latest saved rating if the live USATT lookup is unavailable.
                log.warn("Unable to refresh tournament rating from USATT for membership ID {}", playerRecord.getMembershipId(), e);
            }
        }

        if (modified) {
            usattDataService.saveAllAndFlush(List.of(playerRecord));
        }
    }

    private Date parseJustGoExpirationDate(String expirationDate) {
        if (StringUtils.isBlank(expirationDate)) {
            return null;
        }
        try {
            SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd");
            formatter.setLenient(false);
            return formatter.parse(expirationDate);
        } catch (ParseException e) {
            log.warn("Unable to parse JustGo membership expiration date {}", expirationDate);
            return null;
        }
    }

    private Date laterDate(Date first, Date second) {
        if (first == null) {
            return second;
        }
        return second != null && second.after(first) ? second : first;
    }

    private boolean isSyntheticMembershipRecord(UsattPlayerRecord playerRecord) {
        Long membershipId = playerRecord.getMembershipId();
        Date expirationDate = playerRecord.getMembershipExpirationDate();
        if (membershipId == null || membershipId < 400000 || membershipId > 420000 || expirationDate == null) {
            return false;
        }
        SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");
        String dateValue = formatter.format(expirationDate);
        return "2000-01-01 00:00:00.000".equals(dateValue) || "2021-03-07 11:15:43.111".equals(dateValue);
    }

    /**
     *
     * @param apiPlayerDto
     * @return
     */
    private UsattPlayerRecord toUsattPlayerRecord(ApiPlayerDto apiPlayerDto) {
        UsattPlayerRecord usattPlayerRecord = new UsattPlayerRecord();

        usattPlayerRecord.setMembershipId(Long.parseLong(apiPlayerDto.getMemberNumber()));
        usattPlayerRecord.setFirstName(apiPlayerDto.getFirstName());
        usattPlayerRecord.setLastName(apiPlayerDto.getLastName());
        String gender = StringUtils.equalsIgnoreCase("Female",apiPlayerDto.getGender()) ? "F" : "M";
        usattPlayerRecord.setGender(gender);
        usattPlayerRecord.setCity(apiPlayerDto.getTown());
        usattPlayerRecord.setState(apiPlayerDto.getCounty());
        usattPlayerRecord.setZip(apiPlayerDto.getPostCode());
        usattPlayerRecord.setCountry(apiPlayerDto.getCountry());
        usattPlayerRecord.setHomeClub(apiPlayerDto.getClubName());

        if (apiPlayerDto.getDob() != null) {
            try {
                // "dob": "1990-03-20",
                SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd");
                Date dateOfBirth = formatter.parse(apiPlayerDto.getDob());
                usattPlayerRecord.setDateOfBirth(dateOfBirth);
            } catch (ParseException e) {
                System.out.println("unable to parse date of birth = " + e);
            }
        }
        if (StringUtils.isNotBlank(apiPlayerDto.getMembershipExpirationDate())) {
            try {
                // "endDate": "2025-11-24",
                SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd");
                Date expirationDate = formatter.parse(apiPlayerDto.getMembershipExpirationDate());
                usattPlayerRecord.setMembershipExpirationDate(expirationDate);
            } catch (ParseException e) {
                System.out.println("unable to parse date of birth = " + e);
            }
        }
        usattPlayerRecord.setMembershipType(apiPlayerDto.getMembershipType());
        usattPlayerRecord.setMemberGuid(apiPlayerDto.getId());
        return usattPlayerRecord;
    }

    /**
     * Links Okta profile id with USATT membership id
     * @param usattPlayerRecord
     * @param profileId
     * @return
     */
    @PostMapping("/usattplayer/{profileId}")
    public UsattPlayerRecord linkPlayerToProfile(@RequestBody UsattPlayerRecord usattPlayerRecord,
                                                 @PathVariable String profileId) {
        return this.usattDataService.linkPlayerToProfile(usattPlayerRecord, profileId);
    }

//    @PreAuthorize("hasAuthority('Admins')")
    public void processFile(String filename) {
        RatingsProcessorStatus ratingsProcessorStatus = new RatingsProcessorStatus();
        List<UsattPlayerRecord> usattPlayerRecords = this.usattDataService.readAllPlayersFromFile(filename, ratingsProcessorStatus);
        if (usattPlayerRecords.size() > 0) {
            this.usattDataService.insertPlayerData(usattPlayerRecords, ratingsProcessorStatus);
        }
    }

    /**
     * Checks the availability of a USATT membership ID to determine whether it can be mapped
     * to the currently logged-in user's profile ID.
     *
     * @param membershipId the USATT membership ID to check for availability
     * @param profileId the profile ID of the currently logged-in user
     * @return a ResponseEntity containing a map with a single key "isAvailable".
     *         The value is {@code true} if the membership ID is available (either unmapped or mapped
     *         to the current profile ID), and {@code false} if it is already mapped to another profile ID.
     */
    @GetMapping("/usattplayer/checkavailability")
    public ResponseEntity<Map<String, String>> checkAvailability(
            @RequestParam Long membershipId,
            @RequestParam String profileId) {

        Map<String, String> result = this.usattDataService.checkMembershipAvailability(membershipId, profileId);
        return ResponseEntity.ok(result);
    }
}

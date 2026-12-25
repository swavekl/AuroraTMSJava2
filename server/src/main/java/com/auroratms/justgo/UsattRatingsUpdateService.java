package com.auroratms.justgo;

import com.auroratms.notification.SystemPrincipalExecutor;
import com.auroratms.ratingsprocessing.RatingsProcessorStatus;
import com.auroratms.ratingsprocessing.notification.RatingsProcessingEventPublisher;
import com.auroratms.usatt.UsattDataService;
import com.auroratms.usatt.UsattPlayerRecord;
import com.auroratms.usatt.UsattPlayerRecordRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.opencsv.CSVWriter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@Slf4j
public class UsattRatingsUpdateService {

    private static final int BULK_QUERY_SIZE = 1000;
    private static final long REQUEST_INTERVAL_MS = 1100;
    private static final DateTimeFormatter CSV_DATE_FORMAT = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    @Autowired
    private UsattPlayerRecordRepository playerRecordRepository;

    @Autowired
    private UsattDataService usattDataService;

    @Autowired
    private RatingsProcessingEventPublisher ratingsProcessingEventPublisher;

    private final RestTemplate restTemplate = new RestTemplate();
    private final AtomicBoolean updating = new AtomicBoolean(false);

    @Value("${usatt.ratings.host}")
    private String usattRatingsHost;

    @Value("${usatt.api.key}")
    private String usattApiKey;

    /** Runs an update synchronously. Used by the scheduled job. */
    public void updateRatings(RatingsProcessorStatus status) {
        if (!updating.compareAndSet(false, true)) {
            throw new IllegalStateException("A USATT ratings update is already in progress");
        }
        initializeStatus(status);
        try {
            performUpdate(status);
            if (status.error != null) {
                throw new IllegalStateException(status.error);
            }
        } catch (RuntimeException e) {
            status.error = e.getMessage() != null ? e.getMessage() : "USATT ratings update failed";
            status.phase = "Failed";
            throw e;
        } finally {
            status.endTime = System.currentTimeMillis();
            updating.set(false);
        }
    }

    /** Starts an update in a background thread. Used by the Admin endpoint. */
    public boolean startUpdateAsync(RatingsProcessorStatus status) {
        if (!updating.compareAndSet(false, true)) {
            return false;
        }
        initializeStatus(status);
        try {
            Thread updateThread = new Thread(() -> new SystemPrincipalExecutor() {
                @Override
                protected void taskBody() {
                    performAndFinalize(status);
                }
            }.execute(), "usatt-ratings-update");
            updateThread.start();
        } catch (RuntimeException e) {
            status.error = e.getMessage() != null ? e.getMessage() : "Unable to start USATT ratings update";
            status.phase = "Failed";
            status.endTime = System.currentTimeMillis();
            updating.set(false);
            throw e;
        }
        return true;
    }

    public boolean isUpdateInProgress() {
        return updating.get();
    }

    /** Returns the current USATT tournament rating for one membership ID, or null when unavailable. */
    public Integer getCurrentTournamentRating(Long membershipId) {
        if (membershipId == null) {
            return null;
        }
        String ratingsHostValue = usattRatingsHost.trim();
        String ratingsHost = ratingsHostValue.startsWith("http") ? ratingsHostValue : "https://" + ratingsHostValue;
        String url = ratingsHost.replaceAll("/+$", "") + "/api/v1/ratings/" + membershipId;
        HttpHeaders headers = createApiHeaders(false);

        ResponseEntity<JsonNode> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        JsonNode player = response.getBody();
        if (player == null) {
            return null;
        }
        if (player.path("player").isObject()) {
            player = player.path("player");
        } else if (player.path("data").isObject()) {
            player = player.path("data");
        }
        if (player.path("players").isArray()) {
            JsonNode matchingPlayer = null;
            for (JsonNode candidate : player.path("players")) {
                if (candidate.path("usattId").asLong() == membershipId) {
                    matchingPlayer = candidate;
                    break;
                }
            }
            player = matchingPlayer;
        }

        JsonNode rating = player != null ? player.path("tournament").path("rating") : null;
        if ((rating == null || rating.isMissingNode() || rating.isNull()) && player != null) {
            rating = player.path("tournamentRating");
            if (rating.isMissingNode() || rating.isNull()) {
                rating = player.path("rating");
            }
        }
        if (rating == null || rating.isNull() || rating.isMissingNode()) {
            return null;
        }
        if (rating.canConvertToInt()) {
            return rating.asInt();
        }
        try {
            return Integer.parseInt(rating.asText());
        } catch (NumberFormatException e) {
            log.warn("USATT returned an invalid tournament rating for membership ID {}: {}", membershipId, rating);
            return null;
        }
    }

    private void initializeStatus(RatingsProcessorStatus status) {
        status.error = null;
        status.startTime = System.currentTimeMillis();
        status.endTime = status.startTime;
        status.totalRecords = 0;
        status.processedRecords = 0;
        status.downloadedRecords = 0;
        status.badRecords = 0;
        status.newRecords = 0;
        status.newHistoryRecords = 0;
        status.updatedHistoryRecords = 0;
        status.phase = "Starting USATT ratings update";
    }

    private void performAndFinalize(RatingsProcessorStatus status) {
        try {
            performUpdate(status);
        } catch (Exception e) {
            status.error = e.getMessage() != null ? e.getMessage() : "USATT ratings update failed";
            status.phase = "Failed";
            log.error("USATT ratings update failed", e);
        } finally {
            status.endTime = System.currentTimeMillis();
            updating.set(false);
        }
    }

    private void performUpdate(RatingsProcessorStatus status) {
        long overallStartTime = status.startTime;
        String reportFilename = downloadAllPlayerRecords(status);

        status.phase = "Reading downloaded ratings";
        List<UsattPlayerRecord> records = usattDataService.readAllPlayersFromFile(reportFilename, status);
        status.startTime = overallStartTime;
        status.phase = "Updating ratings";
        if (!records.isEmpty()) {
            usattDataService.insertPlayerData(records, status);
        }

        status.startTime = overallStartTime;
        status.phase = "Refreshing tournament ratings";
        ratingsProcessingEventPublisher.publishRatingsProcessingEndEvent();
        status.endTime = System.currentTimeMillis();
        status.phase = "Finished";
        log.info("USATT ratings update finished: {}", status);
    }

    String downloadAllPlayerRecords(RatingsProcessorStatus status) {
        long start = System.currentTimeMillis();
        String date = LocalDate.now().toString();
        String tempDir = System.getenv("TEMP");
        if (tempDir == null || tempDir.isBlank()) {
            tempDir = System.getenv("TMP");
        }
        if (tempDir == null || tempDir.isBlank()) {
            tempDir = System.getProperty("java.io.tmpdir");
        }

        try {
            File reportFile = new File(tempDir, "players-export-" + date + ".csv");
            String reportFilename = reportFile.getCanonicalPath();
            List<Long> membershipIds = playerRecordRepository.findAllMembershipIds();
            status.phase = "Downloading USATT ratings";
            status.totalRecords = membershipIds.size();
            status.processedRecords = 0;

            List<String> headers = UsattPlayerCsvDto.getHeaderOrder();
            String ratingsHostValue = usattRatingsHost.trim();
            String ratingsHost = ratingsHostValue.startsWith("http") ? ratingsHostValue : "https://" + ratingsHostValue;
            String lookupUrl = ratingsHost.replaceAll("/+$", "") + "/api/v1/ratings/lookup";
            HttpHeaders requestHeaders = createApiHeaders(true);

            try (FileWriter fileWriter = new FileWriter(reportFilename, StandardCharsets.UTF_8);
                 BufferedWriter writer = new BufferedWriter(fileWriter);
                 CSVWriter csvWriter = new CSVWriter(writer)) {
                csvWriter.writeNext(headers.toArray(new String[0]), true);

                for (int startIndex = 0; startIndex < membershipIds.size(); startIndex += BULK_QUERY_SIZE) {
                    int endIndex = Math.min(startIndex + BULK_QUERY_SIZE, membershipIds.size());
                    Map<String, Object> requestBody = new LinkedHashMap<>();
                    requestBody.put("usattIds", membershipIds.subList(startIndex, endIndex));
                    requestBody.put("asOf", date);

                    ResponseEntity<JsonNode> response = postLookupWithRateLimitRetry(
                            lookupUrl, new HttpEntity<>(requestBody, requestHeaders));
                    JsonNode responseBody = response.getBody();
                    if (!response.getStatusCode().is2xxSuccessful() || responseBody == null || !responseBody.path("players").isArray()) {
                        throw new IllegalStateException("USATT bulk ratings lookup returned an invalid response for IDs " + startIndex + "-" + (endIndex - 1));
                    }

                    for (JsonNode player : responseBody.path("players")) {
                        csvWriter.writeNext(toCsvRow(mapUsattPlayerToCsv(player)), true);
                    }
                    csvWriter.flush();
                    status.downloadedRecords += responseBody.path("players").size();
                    status.processedRecords = endIndex;
                    status.endTime = System.currentTimeMillis();
                    log.info("Fetched USATT ratings for {} of {} membership IDs", endIndex, membershipIds.size());

                    if (endIndex < membershipIds.size()) {
                        Thread.sleep(REQUEST_INTERVAL_MS);
                    }
                }
            }

            log.info("Exported {} USATT membership IDs to {} in {} seconds", membershipIds.size(), reportFilename,
                    (System.currentTimeMillis() - start) / 1000);
            return reportFilename;
        } catch (Exception e) {
            throw new IllegalStateException("Unable to fetch USATT player ratings", e);
        }
    }

    private HttpHeaders createApiHeaders(boolean jsonRequestBody) {
        String apiKey = usattApiKey != null ? usattApiKey.trim() : "";
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("usatt.api.key is not configured");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.set("X-API-Key", apiKey);
        if (jsonRequestBody) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return headers;
    }

    private ResponseEntity<JsonNode> postLookupWithRateLimitRetry(String lookupUrl, HttpEntity<Map<String, Object>> request) throws InterruptedException {
        while (true) {
            try {
                return restTemplate.postForEntity(lookupUrl, request, JsonNode.class);
            } catch (HttpClientErrorException.TooManyRequests e) {
                String retryAfter = e.getResponseHeaders() != null
                        ? e.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER) : null;
                long waitSeconds = 60;
                if (retryAfter != null) {
                    try {
                        waitSeconds = Math.max(1, Long.parseLong(retryAfter));
                    } catch (NumberFormatException ignored) {
                        // The API normally provides seconds. Use a full limit window for an HTTP-date or missing header.
                    }
                }
                log.warn("USATT ratings API rate limit reached; retrying the batch in {} seconds", waitSeconds);
                Thread.sleep(waitSeconds * 1000);
            }
        }
    }

    private String[] toCsvRow(UsattPlayerCsvDto row) {
        return new String[]{
                row.getMembershipId(), row.getFirstName(), row.getMiddleName(), row.getNickName(), row.getLastName(),
                row.getDateOfBirth(), row.getZipCode(), row.getGender(), row.getCityTown(), row.getState(),
                row.getPrimaryClub(), row.getFinalRating(), row.getLeagueRating(), row.getRatingAsOfDate(),
                row.getLatestTournamentPlayDate(), row.getLatestMembershipExpiryDate(), row.getLatestMembership(),
                row.getBackgroundCheckExpiry(), row.getBackgroundCheckStatus(), row.getSafesportExpiry(),
                row.getSafesportStatus(), row.getJustGoId(), row.getHardbatRating(), row.getSandpaperRating(),
                row.getDoublesRating()
        };
    }

    private UsattPlayerCsvDto mapUsattPlayerToCsv(JsonNode player) {
        UsattPlayerCsvDto row = new UsattPlayerCsvDto();
        row.setMembershipId(player.path("usattId").asText(""));
        row.setFirstName(player.path("firstName").asText(""));
        row.setMiddleName(player.path("middleName").asText(""));
        row.setLastName(player.path("lastName").asText(""));
        row.setDateOfBirth(apiDateToCsv(player.path("dob").asText("")));
        row.setGender(player.path("gender").asText(""));
        row.setState(player.path("state").asText(""));
        row.setPrimaryClub(player.path("primaryClubName").asText(""));

        JsonNode membership = player.path("membership");
        row.setLatestMembership(membership.path("plan").asText(""));
        row.setLatestMembershipExpiryDate(apiDateToCsv(membership.path("endDate").asText("")));

        JsonNode tournament = player.path("tournament");
        row.setFinalRating(ratingToCsv(tournament.path("rating")));
        row.setLatestTournamentPlayDate(apiDateToCsv(tournament.path("endDate").asText("")));

        JsonNode league = player.path("league");
        row.setLeagueRating(ratingToCsv(league.path("rating")));
        row.setRatingAsOfDate(apiDateToCsv(league.path("endDate").asText("")));

        row.setHardbatRating(ratingToCsv(player.path("hardbat").path("rating")));
        row.setSandpaperRating(ratingToCsv(player.path("sandpaper").path("rating")));
        row.setDoublesRating(ratingToCsv(player.path("doubles").path("rating")));
        row.setJustGoId("");
        return row;
    }

    private String ratingToCsv(JsonNode rating) {
        return rating != null && rating.isNumber() ? rating.asText() : "";
    }

    private String apiDateToCsv(String date) {
        if (date == null || date.isBlank()) {
            return "";
        }
        try {
            return LocalDate.parse(date).format(CSV_DATE_FORMAT);
        } catch (Exception e) {
            log.warn("Unexpected USATT API date format: {}", date);
            return "";
        }
    }
}

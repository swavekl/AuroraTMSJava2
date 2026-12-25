package com.auroratms.ratingsprocessing;

public class RatingsProcessorStatus {

    // phase of processing - reading file, updating player records, writing records history etc.
    public volatile String phase;
    public volatile String error;
    // start & end time
    public volatile long startTime;
    public volatile long endTime;
    public volatile int totalRecords;
    public volatile int processedRecords;
    public volatile Integer downloadedRecords;

    public volatile int badRecords;
    public volatile int newRecords;

    public volatile int newHistoryRecords;
    public volatile int updatedHistoryRecords;
}

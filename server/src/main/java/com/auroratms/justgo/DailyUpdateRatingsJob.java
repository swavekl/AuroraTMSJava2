package com.auroratms.justgo;

import com.auroratms.notification.SystemPrincipalExecutor;
import com.auroratms.ratingsprocessing.RatingsProcessorStatus;
import lombok.extern.slf4j.Slf4j;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class DailyUpdateRatingsJob implements Job {

    @Autowired
    private UsattRatingsUpdateService usattRatingsUpdateService;

    @Value("${auroratms.disable.dailyjob}")
    private String disableDailyJob = "false";

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        if (disableDailyJob.equalsIgnoreCase("true")) {
            log.info("Skipping DailyUpdateRatingsJob");
            return;
        }
        SystemPrincipalExecutor task = new SystemPrincipalExecutor() {
            @Override
            protected void taskBody() {
                log.info("DailyUpdateRatingsJob - BEGIN");
                syncAllRatings();
                log.info("DailyUpdateRatingsJob - END");
            }
        };
        task.execute();
    }

    /** Runs the shared USATT ratings refresh from the scheduled Quartz job. */
    public void syncAllRatings() {
        usattRatingsUpdateService.updateRatings(new RatingsProcessorStatus());
    }
}

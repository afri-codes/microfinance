package tz.com.microfinace.notification.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** SMS sent by an institution in a month (BP-44 cost control, BP-02 metering). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class UsageResponse {
    private String month;
    private long queued;
    private long skipped;
    private long failed;
    /** SMS parts handed to notification-service (what is billed). */
    private long smsParts;
}

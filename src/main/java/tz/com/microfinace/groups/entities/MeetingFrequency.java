package tz.com.microfinace.groups.entities;

public enum MeetingFrequency {
    WEEKLY(7), BIWEEKLY(14), MONTHLY(30);

    private final int days;

    MeetingFrequency(int days) {
        this.days = days;
    }

    public int days() {
        return days;
    }
}

package tz.com.microfinace.notification.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PreviewResponse {
    private String text;
    private int length;
    /** SMS parts at 160 characters each. */
    private int parts;
}

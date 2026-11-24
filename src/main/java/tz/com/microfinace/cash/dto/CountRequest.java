package tz.com.microfinace.cash.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import tz.com.microfinace.cash.entities.CountLine;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Cash counted by denomination. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CountRequest {
    @NotEmpty
    private List<@Valid CountLine> lines;
    @Size(max = 500)
    private String comment;
}

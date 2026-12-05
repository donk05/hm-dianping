package com.hmdp.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SignStatusDTO {
    private Boolean signedToday;
    private Integer consecutiveDays;
    private Integer monthTotalDays;
    private Integer year;
    private Integer month;
    private Integer daysInMonth;
    private List<Integer> signedDays = Collections.emptyList();

    public SignStatusDTO(Boolean signedToday, Integer consecutiveDays, Integer monthTotalDays) {
        this.signedToday = signedToday;
        this.consecutiveDays = consecutiveDays;
        this.monthTotalDays = monthTotalDays;
        this.signedDays = Collections.emptyList();
    }
}

package com.hmdp.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SignStatusDTO {
    private Boolean signedToday;
    private Integer consecutiveDays;
    private Integer monthTotalDays;
}

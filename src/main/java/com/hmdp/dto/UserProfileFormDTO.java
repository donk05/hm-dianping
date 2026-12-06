package com.hmdp.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDate;

@Data
public class UserProfileFormDTO {
    private String nickName;
    private String city;
    private String introduce;
    private Boolean gender;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate birthday;
}

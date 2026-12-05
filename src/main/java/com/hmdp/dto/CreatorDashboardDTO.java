package com.hmdp.dto;

import lombok.Data;

@Data
public class CreatorDashboardDTO {
    private Integer blogCount;
    private Long totalLikes;
    private Long totalFavorites;
    private Long totalViews;
    private Integer credits;
    private Integer consecutiveSignDays;
    private Integer monthSignDays;
    private Integer fans;
    private Integer followee;
}

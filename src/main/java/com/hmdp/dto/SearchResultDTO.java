package com.hmdp.dto;

import com.hmdp.entity.Blog;
import com.hmdp.entity.Shop;
import lombok.Data;

import java.util.Collections;
import java.util.List;

@Data
public class SearchResultDTO {
    private String keyword;
    private String type;
    private List<Shop> shops = Collections.emptyList();
    private List<Blog> blogs = Collections.emptyList();
    private List<UserDTO> users = Collections.emptyList();
    private Long shopTotal = 0L;
    private Long blogTotal = 0L;
    private Long userTotal = 0L;
}

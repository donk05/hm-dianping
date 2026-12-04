package com.hmdp.dto;

import com.hmdp.entity.Banner;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Shop;
import com.hmdp.entity.ShopType;
import com.hmdp.entity.Voucher;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class HomeFeedDTO {
    private List<Banner> banners;
    private List<ShopType> types;
    private List<Voucher> liveDrops;
    private List<Shop> featuredShops;
    private List<Blog> hotBlogs;
    private Long todayUv;
    private Long serverNowMillis;
}

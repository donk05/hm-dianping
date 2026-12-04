package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.Banner;

import java.util.List;

public interface IBannerService extends IService<Banner> {
    List<Banner> listActiveBanners();

    Result queryActiveBanners();
}

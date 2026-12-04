package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.IBannerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController
@RequestMapping("/banner")
public class BannerController {

    @Resource
    private IBannerService bannerService;

    @GetMapping("/list")
    public Result queryActiveBanners() {
        return bannerService.queryActiveBanners();
    }
}

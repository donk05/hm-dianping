package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.Banner;
import com.hmdp.mapper.BannerMapper;
import com.hmdp.service.IBannerService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class BannerServiceImpl extends ServiceImpl<BannerMapper, Banner> implements IBannerService {

    @Override
    public List<Banner> listActiveBanners() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<Banner> all = list(new QueryWrapper<Banner>()
                    .eq("status", 1)
                    .orderByAsc("sort")
                    .orderByAsc("id"));
            if (all == null || all.isEmpty()) {
                return Collections.emptyList();
            }
            return all.stream()
                    .filter(b -> b != null
                            && (b.getBeginTime() == null || !now.isBefore(b.getBeginTime()))
                            && (b.getEndTime() == null || !now.isAfter(b.getEndTime())))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("查询首页 Banner 失败，返回空列表兜底", e);
            return Collections.emptyList();
        }
    }

    @Override
    public Result queryActiveBanners() {
        return Result.ok(listActiveBanners());
    }
}

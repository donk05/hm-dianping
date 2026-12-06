package com.hmdp.controller;

import cn.hutool.core.util.StrUtil;
import com.hmdp.dto.Result;
import com.hmdp.service.IFavoriteService;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/favorite")
public class FavoriteController {

    @Resource
    private IFavoriteService favoriteService;

    @PutMapping("/{targetType}/{targetId}")
    public Result toggleFavorite(
            @PathVariable("targetType") Integer targetType,
            @PathVariable("targetId") Long targetId) {
        return favoriteService.toggleFavorite(targetType, targetId);
    }

    @GetMapping("/check")
    public Result checkFavorite(
            @RequestParam("targetType") Integer targetType,
            @RequestParam(value = "targetId", required = false) Long targetId,
            @RequestParam(value = "targetIds", required = false) String targetIdsRaw) {
        List<Long> targetIds = parseTargetIds(targetIdsRaw);
        return favoriteService.checkFavorite(targetType, targetId, targetIds);
    }

    @GetMapping("/mine")
    public Result queryMyFavorites(
            @RequestParam("targetType") Integer targetType,
            @RequestParam(value = "current", defaultValue = "1") Integer current) {
        return favoriteService.queryMyFavorites(targetType, current);
    }

    private List<Long> parseTargetIds(String raw) {
        if (StrUtil.isBlank(raw)) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = StrUtil.trim(part);
            if (StrUtil.isBlank(trimmed)) {
                continue;
            }
            try {
                ids.add(Long.valueOf(trimmed));
            } catch (NumberFormatException ignored) {
            }
        }
        return ids;
    }
}

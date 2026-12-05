package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.Favorite;

import java.util.List;

public interface IFavoriteService extends IService<Favorite> {

    Result toggleFavorite(Integer targetType, Long targetId);

    Result checkFavorite(Integer targetType, Long targetId, List<Long> targetIds);

    Result queryMyFavorites(Integer targetType, Integer current);
}

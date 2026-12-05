package com.hmdp.service;

import com.hmdp.dto.Result;
import com.hmdp.entity.Follow;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IFollowService extends IService<Follow> {

    Result follow(Long followUserId, Boolean isFollow);

    Result doFollowInTx(Long userId, Long followUserId, boolean isFollow);

    Result isFollow(Long followUserId);

    Result commonFollow(Long followUserId);

    Result queryFans(Long userId, Integer current);

    Result queryFollowees(Long userId, Integer current);
}

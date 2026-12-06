package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.PasswordFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserProfileFormDTO;
import com.hmdp.entity.User;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IUserService extends IService<User> {

    Result sendCode(String phone);

    Result sendCodeForCurrentUser();

    Result login(LoginFormDTO loginForm);

    Result logout(String token);

    Result updatePassword(PasswordFormDTO passwordForm);

    Result updateProfile(UserProfileFormDTO form, String token);

    Result updateAvatar(String avatarPath, String token);

    Result queryCreatorDashboard();

    Result sign();

    Result signCount();

    Result signStatus();

}

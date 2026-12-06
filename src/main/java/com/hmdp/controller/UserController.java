package com.hmdp.controller;


import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.PasswordFormDTO;
import com.hmdp.dto.PublicUserInfoDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.dto.UserProfileFormDTO;
import com.hmdp.entity.User;
import com.hmdp.entity.UserInfo;
import com.hmdp.service.IUserInfoService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;

/**
 * <p>
 * 前端控制器
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@RestController
@RequestMapping("/user")
public class UserController {

    @Resource
    private IUserService userService;

    @Resource
    private IUserInfoService userInfoService;

    /**
     * 发送手机验证码
     */
    @PostMapping("code")
    public Result sendCode(@RequestParam("phone") String phone) {
        return userService.sendCode(phone);
    }

    /**
     * 向当前登录用户绑定手机号发送验证码（用于设置/修改密码）
     */
    @PostMapping("/code/me")
    public Result sendCodeForCurrentUser() {
        return userService.sendCodeForCurrentUser();
    }

    /**
     * 登录功能
     * @param loginForm 登录参数，包含手机号、验证码；或者手机号、密码
     */
    @PostMapping("/login")
    public Result login(@RequestBody LoginFormDTO loginForm) {
        return userService.login(loginForm);
    }

    /**
     * 登出功能
     * @return 无
     */
    @PostMapping("/logout")
    public Result logout(HttpServletRequest request) {
        return userService.logout(request.getHeader("authorization"));
    }

    /**
     * 设置或修改当前登录用户的密码
     */
    @PutMapping("/password")
    public Result updatePassword(@RequestBody PasswordFormDTO passwordForm) {
        return userService.updatePassword(passwordForm);
    }

    /**
     * 编辑当前登录用户的个人资料（昵称、城市、简介、性别、生日）并同步刷新登录会话缓存
     */
    @PutMapping("/profile")
    public Result updateProfile(@RequestBody UserProfileFormDTO profileForm, HttpServletRequest request) {
        String token = request == null ? null : request.getHeader("authorization");
        return userService.updateProfile(profileForm, token);
    }

    /**
     * 当前登录用户的创作者数据看板（作品数、获赞、被收藏、阅读 UV、积分与连签）
     */
    @GetMapping("/dashboard")
    public Result dashboard() {
        return userService.queryCreatorDashboard();
    }

    @GetMapping("/me")
    public Result me() {
        UserDTO user = UserHolder.getUser();
        return Result.ok(user);
    }

    @GetMapping("/info/{id}")
    public Result info(@PathVariable("id") Long userId) {
        UserInfo info = userInfoService.getById(userId);
        if (info == null) {
            return Result.ok();
        }
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser != null && userId != null && userId.equals(currentUser.getId())) {
            info.setCreateTime(null);
            info.setUpdateTime(null);
            return Result.ok(info);
        }
        PublicUserInfoDTO publicInfo = new PublicUserInfoDTO(
                info.getUserId(),
                info.getCity(),
                info.getIntroduce(),
                info.getFans(),
                info.getFollowee(),
                info.getGender()
        );
        return Result.ok(publicInfo);
    }

    @GetMapping("/{id}")
    public Result queryUserById(@PathVariable("id") Long userId) {
        User user = userService.getById(userId);
        if (user == null) {
            return Result.ok();
        }
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        return Result.ok(userDTO);
    }

    @PostMapping("/sign")
    public Result sign() {
        return userService.sign();
    }

    @GetMapping("/sign/count")
    public Result signCount() {
        return userService.signCount();
    }

    @GetMapping("/sign/status")
    public Result signStatus() {
        return userService.signStatus();
    }
}

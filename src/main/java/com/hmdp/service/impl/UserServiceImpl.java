package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import javax.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
@Slf4j
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {


    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private RedisTemplate<Object, Object> redisTemplate;

    @Override
    public Result sendCode(String phone, HttpSession session) {
        //1.校验手机号
        if(RegexUtils.isPhoneInvalid(phone)) {


            //2.不符合，返回错误信息
            return Result.fail("手机号格式不正确");
        }

        //3.符合，生成验证码
        String code = RandomUtil.randomNumbers(6);


        //4，保存验证码到session里
        stringRedisTemplate.opsForValue().set( RedisConstants.LOGIN_CODE_KEY+phone,code,RedisConstants.LOGIN_CODE_TTL, TimeUnit.MINUTES);


        //5.发送验证码
        log.debug("发送验证码成功，验证码：{}",code);

         //返回ok
        return Result.ok();
    }



    @Override
    public Result login(LoginFormDTO loginForm, HttpSession session) {
        //校验手机号
        String phone = loginForm.getPhone();
        if(RegexUtils.isPhoneInvalid(phone)){
            return Result.fail("手机号格式错误");
        }

        //校验redis里的验证码
        String Cachecode = stringRedisTemplate.opsForValue().get(RedisConstants.LOGIN_CODE_KEY+phone);

        String code = loginForm.getCode();
        if(Cachecode==null || !Cachecode.equals(code)){
            //不一致呢个，报错
            return Result.fail("验证码错误");
        }

        //一致，根据手机号查用户（使用mybatis-plus)
        User user = query().eq("phone", phone).one();
        //判断用户是否存在
        if(user == null){
            //6.不存在，创建新用户
            user=createWithPhone(phone);

        }
        //7.保存用户信息到redis
        //7.1生成token，作登录令牌
        String token = UUID.randomUUID().toString(true);


        //7.2把user对象转为hash Map 存储
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        //Map<String, Object> userMap = BeanUtil.beanToMap(userDTO);
        Map<String, String> userMap = new HashMap<>();
        userMap.put("id", userDTO.getId().toString());
        userMap.put("nickName", userDTO.getNickName());
        userMap.put("icon", userDTO.getIcon());

        //7.3存储
        stringRedisTemplate.opsForHash().putAll(RedisConstants.LOGIN_USER_KEY+token,userMap);
        stringRedisTemplate.expire(RedisConstants.LOGIN_USER_KEY+token,RedisConstants.LOGIN_USER_TTL,TimeUnit.MINUTES);



        //7.4把token返回给客户端

        return Result.ok(token);
    }


    //用户今日签到
    @Override
    public Result sign() {
        //获取用户
        Long id = UserHolder.getUser().getId();
        //获取日期
        LocalDateTime now = LocalDateTime.now();
        String date = now.format(DateTimeFormatter.ofPattern("yyyyMM"));
        //拼接key
        String key = RedisConstants.USER_SIGN_KEY+id+date;
        //获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        //写入redis setbit key offset 1
        stringRedisTemplate.opsForValue().setBit(key,dayOfMonth-1,true);
        return Result.ok();
    }

    //统计连续签到天数
    @Override
    public Result signCount() {
        //获取用户
        Long id = UserHolder.getUser().getId();
        //获取日期
        LocalDateTime now = LocalDateTime.now();
        String date = now.format(DateTimeFormatter.ofPattern("yyyyMM"));
        //拼接key
        String key = RedisConstants.USER_SIGN_KEY+id+date;
        //获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        //1.获取本月戒指今天为止所有的签到记录，返回的是十进制，再处理
        List<Long> result = stringRedisTemplate.opsForValue().bitField(
                key, BitFieldSubCommands.create()
                        .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth)).valueAt(0)
        );
        if (result == null || result.isEmpty()) {
            return Result.ok(0);
        }
        Long num = result.get(0);
        if(num == null || num==0){
            return Result.ok(0);
        }
        //2.循环遍历
        int cnt=0;
        while(true) {
            //3.与1做与运算，得到最后一个bit位
            if((num&1)==0){
                break;
            }
            else{
                cnt++;
            }
            //3.1为0 未签到结束
            //3.2为1，计数器+1
            num>>>=1;
        }
        return Result.ok(cnt);
    }

    private User createWithPhone(String phone) {
        User user = new User();
        user.setPhone(phone);
        user.setNickName(SystemConstants.USER_NICK_NAME_PREFIX +RandomUtil.randomString(10));
        //保存用户-mybatis-plus
        save(user);
        return user;
    }
}


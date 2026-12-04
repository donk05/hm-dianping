package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.dto.SystemNowDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/system")
public class SystemController {

    @GetMapping("/now")
    public Result now() {
        return Result.ok(new SystemNowDTO(
                System.currentTimeMillis(),
                LocalDateTime.now().toString()
        ));
    }
}

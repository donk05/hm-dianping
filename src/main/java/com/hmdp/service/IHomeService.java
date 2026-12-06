package com.hmdp.service;

import com.hmdp.dto.Result;

public interface IHomeService {
    Result queryHomeFeed(String clientFingerprint);
}

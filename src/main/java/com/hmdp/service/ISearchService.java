package com.hmdp.service;

import com.hmdp.dto.Result;

public interface ISearchService {

    Result search(String keyword, String type, Integer current);

    Result queryHotKeywords(Integer limit);
}

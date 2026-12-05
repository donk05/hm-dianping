package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.ISearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController
@RequestMapping("/search")
public class SearchController {

    @Resource
    private ISearchService searchService;

    @GetMapping
    public Result search(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "type", defaultValue = "all") String type,
            @RequestParam(value = "current", defaultValue = "1") Integer current) {
        return searchService.search(keyword, type, current);
    }

    @GetMapping("/hot")
    public Result hotKeywords(@RequestParam(value = "limit", defaultValue = "10") Integer limit) {
        return searchService.queryHotKeywords(limit);
    }
}

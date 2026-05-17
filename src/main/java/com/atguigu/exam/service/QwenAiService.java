package com.atguigu.exam.service;

/**
 * 千问 AI服务接口
 * 用于调用千问 API生成题目
 */
public interface QwenAiService {

    /**
     * 调用大模型
     * @param prompt
     * @return
     */
    String callForQwen(String prompt);

} 
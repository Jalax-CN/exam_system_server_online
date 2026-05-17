package com.atguigu.exam.config;

import com.atguigu.exam.service.QwenAiService;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


/**
 * 千问 AI服务实现类
 * 调用千问 API智能生成题目
 */
@Slf4j
@Configuration
public class QwenAiServiceFactory {

    @Autowired
    private ChatModel myQwenChatModel;

    @Bean
    public QwenAiService qwenAiService(){
        //构造AI service
        QwenAiService qwenAiService = AiServices.builder(QwenAiService.class)
                .chatModel(myQwenChatModel)  //设置模型
                .build();
        return qwenAiService;




    }

} 
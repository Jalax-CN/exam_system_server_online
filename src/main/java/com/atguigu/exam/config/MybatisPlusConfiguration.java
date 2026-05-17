package com.atguigu.exam.config;


import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MybatisPlus配置类
 */
@MapperScan("com.atguigu.exam.mapper")
@Configuration
public class MybatisPlusConfiguration {

    /**
     * 创建MybatisPlusInterceptor拦截器对象
     * @return
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        //mybatis-plus
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL)); //配置分页插件
        return interceptor;
    }
}

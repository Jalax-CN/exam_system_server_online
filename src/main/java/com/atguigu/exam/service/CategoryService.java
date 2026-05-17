package com.atguigu.exam.service;

import com.atguigu.exam.entity.Category;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface CategoryService extends IService<Category> {


    /**
     * 查询分类列表同时查询分类的题目数量
     * @return
     */
    List<Category> findCategoryList();

    /**
     * 查询分类树状列表
     * @return
     */
    List<Category> findCategoryTreeList();

    /**
     * 保存分类信息
     * @param category
     */
    void saveCategory(Category category);

    /**
     * 修改分类信息
     * @param category
     */
    void updateCategory(Category category);

    /**
     * 删除分类信息
     * @param id
     */
    void removeCategory(Long id);
}
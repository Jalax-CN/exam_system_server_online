package com.atguigu.exam.service.impl;


import com.atguigu.exam.entity.Category;
import com.atguigu.exam.entity.Question;
import com.atguigu.exam.mapper.CategoryMapper;
import com.atguigu.exam.mapper.QuestionMapper;
import com.atguigu.exam.service.CategoryService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.stream.Collectors;


@Slf4j
@Service
public class CategoryServiceImpl extends ServiceImpl<CategoryMapper, Category> implements CategoryService {


    @Autowired
    private QuestionMapper questionMapper;

    /**
     * 查询分类列表同时查询分类的题目数量
     *
     * @return
     */
    @Override
    public List<Category> findCategoryList() {
        //1. 查询所有分类信息集合
        LambdaQueryWrapper<Category> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.orderByAsc(Category::getSort);//sort正序排序
        List<Category> categoryList = list(queryWrapper);

        //2. QuestionMapper 定义查询方法，category_id进行分组，并且统计每个分类下的count
        //Map{category_id:14 ,count:1}
        List<Map<String, Long>> mapList = questionMapper.selectCategoryQuestionCount();

        //3. 题目查询的分类的题目数量赋值给分类集合
        //将mapList转为map ->14:1
        Map<Long, Long> countMap = mapList.stream().collect(Collectors.toMap(m -> m.get("category_id"), m -> m.get("count")));
        for (Category category : categoryList) {
            Long id = category.getId();
            category.setCount(countMap.getOrDefault(id, 0L));
        }

        //4. 返回查询集合
        return categoryList;
    }


    /**
     * 查询分类树状列表
     *
     * @return
     */
    @Override
    public List<Category> findCategoryTreeList() {
        //1. 查询所有分类信息集合
        LambdaQueryWrapper<Category> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.orderByAsc(Category::getSort);//sort正序排序
        List<Category> categoryList = list(queryWrapper);

        //2. QuestionMapper 定义查询方法，category_id进行分组，并且统计每个分类下的count
        //Map{category_id:14 ,count:1}
        List<Map<String, Long>> mapList = questionMapper.selectCategoryQuestionCount();

        //3. 题目查询的分类的题目数量赋值给分类集合
        //将mapList转为map ->14:1
        Map<Long, Long> countMap = mapList.stream().collect(Collectors.toMap(m -> m.get("category_id"), m -> m.get("count")));
        for (Category category : categoryList) {
            Long id = category.getId();
            category.setCount(countMap.getOrDefault(id, 0L));
        }

        //4. 分类信息进行分组 (parent_id) stream流分组
        //key:parent_id
        //value:List<Category>
        Map<Long, List<Category>> longListMap = categoryList.stream().collect(Collectors.groupingBy(Category::getParentId));


        //5.筛选分类信息(获取一级分类)
        List<Category> parentCategoryList = categoryList.stream().filter(c -> c.getParentId() == 0).collect(Collectors.toList());

        //6.给一级分类循环，获取子分类，并且计算count （父分类的count + 所有子分类的count）
        for (Category parentCategory : parentCategoryList) {
            List<Category> sonCategoryList = longListMap.getOrDefault(parentCategory.getId(), new ArrayList<>());
            parentCategory.setChildren(sonCategoryList);
            Long sonCount = sonCategoryList.stream().collect(Collectors.summingLong(Category::getCount));
            parentCategory.setCount(parentCategory.getCount() + sonCount);
        }
        return parentCategoryList;
    }

    /**
     * 保存分类信息
     *
     * @param category
     */
    @Override
    public void saveCategory(Category category) {
        //1. 当前父分类下不能存在同名的子分类
        LambdaQueryWrapper<Category> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Category::getParentId, category.getParentId()); //当前父分类下
        queryWrapper.eq(Category::getName, category.getName());  //同名
        long count = count(queryWrapper);
        if (count > 0) {
            throw new RuntimeException("%s父分类下，已经存在名为：%s的子分类信息！本次添加失败!".formatted(category.getParentId(), category.getName()));
        }
        //2. 添加分类信息
        save(category);
    }

    /**
     * 修改分类信息
     *
     * @param category
     */
    @Override
    public void updateCategory(Category category) {
        //1. 当前父分类下不能存在同名的子分类,可以和自己一样
        LambdaQueryWrapper<Category> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Category::getParentId, category.getParentId()); //当前父分类下
        queryWrapper.eq(Category::getName, category.getName()); //同名
        queryWrapper.ne(Category::getId, category.getId()); // 不是同一个
        long count = count(queryWrapper);
        if (count > 0) {
            throw new RuntimeException("%s父分类下，已经存在名为：%s的子分类信息！本次更新失败!".formatted(category.getParentId(), category.getName()));
        }

        //2. 修改分类信息
        updateById(category);
    }

    /**
     * 删除分类信息
     * @param id
     */
    @Override
    public void removeCategory(Long id) {
        //1. 判断是不是一级分类
        Category category = getById(id);
        if (category == null) {
            log.debug("删除分类接口调用成功！删除的分类ID为：{}，该分类不存在！",id);
            return;
        }
        if (category.getParentId() == 0) {
            throw new RuntimeException("该分类是父分类，不能删除！");
        }
        //2. 判断有无关联的题目
        LambdaQueryWrapper<Question> questionLambdaQueryWrapper = new LambdaQueryWrapper<>();
        questionLambdaQueryWrapper.eq(Question::getCategoryId, id);
        Long count = questionMapper.selectCount(questionLambdaQueryWrapper);
        if (count > 0) {
            throw new RuntimeException("该分类下有关联的题目，不能删除！");
        }
        //3. 删除分类信息
        removeById(id);

    }
}
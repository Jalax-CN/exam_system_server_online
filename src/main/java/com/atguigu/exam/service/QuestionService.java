package com.atguigu.exam.service;

import com.atguigu.exam.entity.Question;
import com.atguigu.exam.vo.AiGenerateRequestVo;
import com.atguigu.exam.vo.QuestionImportVo;
import com.atguigu.exam.vo.QuestionQueryVo;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 题目业务服务接口 - 定义题目相关的业务逻辑
 * <p>
 * Spring Boot三层架构教学要点：
 * 1. Service层：业务逻辑层，位于Controller和Mapper之间
 * 2. 接口设计：定义业务方法规范，便于不同实现类的切换
 * 3. 继承IService：使用MyBatis Plus提供的通用服务接口，减少重复代码
 * 4. 事务管理：Service层是事务的边界，复杂业务操作应该加@Transactional
 * 5. 业务封装：将复杂的数据操作封装成有业务意义的方法
 * <p>
 * MyBatis Plus教学：
 * - IService<T>：提供基础的CRUD方法（save、update、remove、list等）
 * - 自定义方法：在接口中定义特定业务需求的方法
 * - 实现类：继承ServiceImpl<Mapper, Entity>并实现自定义业务方法
 * <p>
 * 设计原则：
 * - 单一职责：专门处理题目相关的业务逻辑
 * - 开闭原则：通过接口定义，便于扩展新的实现
 * - 依赖倒置：Controller依赖接口而不是具体实现
 *
 * @author 智能学习平台开发团队
 * @version 1.0
 */
public interface QuestionService extends IService<Question> {


    /**
     * 分页查询题目列表 进行分步查询 嵌套查询实现
     *
     * @param questionPage
     * @param questionQueryVo
     */
    void queryQuestionListByPage(Page<Question> questionPage, QuestionQueryVo questionQueryVo);

    /**
     * 分页查询题目列表  java代码进行处理
     *
     * @param questionPage
     * @param questionQueryVo
     */
    void queryQuestionListByStream(Page<Question> questionPage, QuestionQueryVo questionQueryVo);

    /**
     * 根据id查询题目详情
     *
     * @param id
     * @return
     */
    Question queryQuestionById(Long id);

    /**
     * 保存题目信息
     */
    void saveQuestion(Question question);

    /**
     * 修改题目信息
     * @param question
     */
    void updateQuestion(Question question);

    /**
     * 删除题目信息
     * @param id
     */
    void removeQuestion(Long id);


    /**
     * 查询热门题目列表
     *
     * @param size
     * @return
     */
    List<Question> queryPopularList(Integer size);

    /**
     * 根据文件生成预览数据集合
     * @param file
     * @return
     */
    List<QuestionImportVo> previewExcel(MultipartFile file) throws IOException;

    /**
     * 批量导入题目
     * @param questions
     * @return
     */
    String importQuestions(List<QuestionImportVo> questions);



    /**
     * 使用AI批量生成题目
     * @param request 生成题目的参数
     * @return  返回的预览数据参数
     */
    List<QuestionImportVo> aiGenerateQuestions(AiGenerateRequestVo request);
}
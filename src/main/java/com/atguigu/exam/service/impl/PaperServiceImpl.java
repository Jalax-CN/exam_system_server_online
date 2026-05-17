package com.atguigu.exam.service.impl;


import com.atguigu.exam.entity.ExamRecord;
import com.atguigu.exam.entity.Paper;
import com.atguigu.exam.entity.PaperQuestion;
import com.atguigu.exam.entity.Question;
import com.atguigu.exam.mapper.ExamRecordMapper;
import com.atguigu.exam.mapper.PaperMapper;
import com.atguigu.exam.mapper.QuestionMapper;
import com.atguigu.exam.service.PaperQuestionService;
import com.atguigu.exam.service.PaperService;
import com.atguigu.exam.vo.AiPaperVo;
import com.atguigu.exam.vo.PaperVo;
import com.atguigu.exam.vo.RuleVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ObjectUtils;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;


/**
 * 试卷服务实现类
 */
@Slf4j
@Service
public class PaperServiceImpl extends ServiceImpl<PaperMapper, Paper> implements PaperService {


    @Autowired
    private PaperQuestionService paperQuestionService;

    @Autowired
    private QuestionMapper questionMapper;

    @Autowired
    private ExamRecordMapper examRecordMapper;

    /**
     * 手动创建试卷
     *
     * @param paperVo
     * @return
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Paper creatPaper(PaperVo paperVo) {
        //1. 完善试卷基本信息
        Paper paper = new Paper();
        BeanUtils.copyProperties(paperVo, paper);
        paper.setStatus("DRAFT");  //设置默认状态

        // 检查是否传入题目信息 (空在这里就结束了)
        if (ObjectUtils.isEmpty(paperVo.getQuestions())) {
            paper.setTotalScore(BigDecimal.ZERO);
            paper.setQuestionCount(0);
            //保存题目信息
            save(paper); //自动主键回显
            log.warn("当前题目：{} 没有组装题目，只能用于试卷编辑，不能用于考试！", paper);
            return paper;
        }

        // 计算总题目数
        paper.setQuestionCount(paperVo.getQuestions().size());
        // 计算总分数
        Optional<BigDecimal> totalScore = paperVo.getQuestions().values().stream().reduce(BigDecimal::add);
        //int totalScore = paperVo.getQuestions().values().stream().mapToInt(b -> b.intValue()).sum();
        paper.setTotalScore(totalScore.get());

        //2. 保存 试卷信息 对象（试卷的主键）
        save(paper);
        log.info("当前试卷勾选了题目信息，正常进行计算和保存！试卷对象信息为：{}", paper);


        //3. 判断试卷是否携带了题目合集，
        //4. 题目集合的map -> 试卷题目中间表对象集合
        List<PaperQuestion> paperQuestionList = paperVo.getQuestions().entrySet().stream()
                .map(entry -> new PaperQuestion(paper.getId().intValue(), Long.valueOf(entry.getKey()), entry.getValue()))
                .collect(Collectors.toList());
        //5. 试卷 题目中间表 的业务批量插入方法完成批量插入即可
        paperQuestionService.saveBatch(paperQuestionList);
        //6. 返回试卷对象信息
        return paper;


    }

    /**
     * 智能组卷
     *
     * @param aiPaperVo
     * @return
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Paper aiCreatePaperW(AiPaperVo aiPaperVo) {
        //1. 完善试卷基本信息 保存 试卷信息 获得回显id
        Paper paper = new Paper();
        BeanUtils.copyProperties(aiPaperVo, paper);
        paper.setStatus("DRAFT");  //设置默认状态
        save(paper); //保存 paper 主键回显

        //2. 循环每个规则，在规则下随机获得符合条件数量的题目
        //总题目数量
        int questionCount = 0;
        //总分数
        BigDecimal totalScore = BigDecimal.ZERO;

        for (RuleVo rule : aiPaperVo.getRules()) {
            //校验规则需要的题目是否为0 是则跳过本次循环
            if (rule.getCount() == 0) {
                log.debug("{}类别规则下，要求题目数量为0，直接跳出，不出题", rule.getType().name());
                continue;
            }
            //3. 将随机获得的题目转成 PaperQuestion 对象,进行当前规则下的批量保存
            //设置查询条件
            LambdaQueryWrapper<Question> questionLambdaQueryWrapper = new LambdaQueryWrapper<>();
            questionLambdaQueryWrapper.eq(Question::getType, rule.getType());
            //categoryId可能为空，没有类别就选择所有
            questionLambdaQueryWrapper.in(!ObjectUtils.isEmpty(rule.getCategoryIds()), Question::getCategoryId,
                    rule.getCategoryIds());
            //查询符合条件的所有题目集合
            List<Question> questionAllList = questionMapper.selectList(questionLambdaQueryWrapper);
            //校验 可能满足的题目集合为null 跳出本次循环
            if (ObjectUtils.isEmpty(questionAllList)) {
                log.debug("{}类别规则下，没有满足条件的题目，直接跳出，不出题", rule.getType().name());
                continue;
            }
            //校验 满足规则题目的数量和规则需要的题目数量要对比，谁小要谁
            int realNumber = Math.min(rule.getCount(), questionAllList.size());
            //4. 计算题目数量和分数
            questionCount += realNumber; //进行题目数量累加
            totalScore = totalScore.add(BigDecimal.valueOf((long) realNumber * rule.getScore()));

            //随机选出符合条件的题目集合
            //打乱原有题目集合
            Collections.shuffle(questionAllList);
            //选出题目集合
            List<Question> questionList = questionAllList.subList(0, realNumber);
            //集合题目 转成 PaperQuestion 对象集合
            List<PaperQuestion> paperQuestionList = questionList.stream().map(q -> new PaperQuestion(paper.getId().intValue()
                    , q.getId(), BigDecimal.valueOf(rule.getScore()))).collect(Collectors.toList());
            //进行批量数据保存 中间表
            paperQuestionService.saveBatch(paperQuestionList);
        }
        //5. 修改试卷分数和题目数量
        paper.setTotalScore(totalScore);
        paper.setQuestionCount(questionCount);
        log.info("");

        //6.修改试卷对象
        updateById(paper);
        //7.返回试卷结构
        return paper;
    }


    /**
     * 更新试卷信息
     *
     * @param id
     * @param paperVo
     * @return
     */
    @Override
    public Paper updatePaper(Integer id, PaperVo paperVo) {
        //1. 原试卷对象 校验 启动状态下不可修改
        Paper paper = getById(id);
        if ("PUBLISHED".equals(paper.getStatus())) {
            throw new RuntimeException("当前试卷：%s 处于发布状态，无法修改！".formatted(id));
        }
        //2. 更新后的试卷名字不能重复
        LambdaQueryWrapper<Paper> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.ne(Paper::getId, id);
        queryWrapper.eq(Paper::getName, paperVo.getName());
        long count = count(queryWrapper);
        if (count > 0) {
            throw new RuntimeException("更新后的试卷：%s 与其他的试卷同名，更新失败！".formatted(paperVo.getName()));
        }

        //新的属性赋值给覆盖原来的属性进行更新
        BeanUtils.copyProperties(paperVo,paper);
        // 设置题目总数量
        paper.setQuestionCount(paperVo.getQuestions().size());
        //总分数
        Optional<BigDecimal> totalScore = paperVo.getQuestions().values().stream().reduce(BigDecimal::add);
        paper.setTotalScore(totalScore.get());

        //试卷表一对一直接更新
        updateById(paper);
        //更新试卷题目中间表 对多关系直接删除再插入新题目
        //删除
        LambdaQueryWrapper<PaperQuestion> paperQuestionLambdaQueryWrapper =new LambdaQueryWrapper<>();
        paperQuestionLambdaQueryWrapper.eq(PaperQuestion::getPaperId,id);
        paperQuestionService.remove(paperQuestionLambdaQueryWrapper);

        //插入
        List<PaperQuestion> paperQuestionList = paperVo.getQuestions().entrySet().stream()
                .map(entry -> new PaperQuestion(paper.getId().intValue(), Long.valueOf(entry.getKey()), entry.getValue()))
                .collect(Collectors.toList());
        paperQuestionService.saveBatch(paperQuestionList);

        return paper;
    }

    /**
     * 删除试卷
     * @param id
     */
    @Override
    public void removePaper(Integer id) {
        //前置校验
        Paper paper = getById(id);
        //判断是否为启动状态
        if ("PUBLISHED".equals(paper.getStatus())){
            throw new RuntimeException("id= %s 的试卷正处于发布状态，不可删除，需要先改为草稿状态".formatted(id));
        }
        //判断是否有考试正在引用试卷
        LambdaQueryWrapper<ExamRecord> examRecordLambdaQueryWrapper =new LambdaQueryWrapper<>();
        examRecordLambdaQueryWrapper.eq(ExamRecord::getExamId,id);
        Long count = examRecordMapper.selectCount(examRecordLambdaQueryWrapper);
        if (count > 0 ){
            throw new RuntimeException("当前id = %s 的试卷，关联了%s条考试记录，无法直接删除".formatted(id,count));
        }

        //删除自身
        removeById(id);
        //删除子表(试卷和题目中间表)
        LambdaQueryWrapper<PaperQuestion> paperQuestionLambdaQueryWrapper =new LambdaQueryWrapper<>();
        paperQuestionLambdaQueryWrapper.eq(PaperQuestion::getPaperId,id);
        paperQuestionService.remove(paperQuestionLambdaQueryWrapper);



    }

    /**
     * 根据 id 查询试卷详细
     * @param id
     * @return
     */
    @Override
    public Paper getPaperById(Integer id) {
        //1. 根据id 查询试卷对象
        Paper paper = getById(id);
        //2. 多表查询，试卷id -》 对应题目集合
        List<Question> questionList = questionMapper.selectQuestionByPaperId(id);

        //校验：试卷对应的题目是否为空
        if(ObjectUtils.isEmpty(questionList)){
            log.warn("试卷没有题目，不能用于考试！可以用于后续修改！");
            return paper;
        }

        //3. 对题目集合进行排序 选择题 -》判断题 -》简答题
        questionList.sort((q1,q2) -> Integer.compare(typeToInt(q1.getType()),typeToInt(q2.getType())));
        //4. 题目集合赋予试卷对象
        paper.setQuestions(questionList);
        //5. 返回完整试卷对象
        return paper;
    }

    /**
     * 将题目类型转换为数字 方便进行排序
     * @param type
     * @return
     */
    private int typeToInt(String type){
        switch (type){
            case "CHOICE": return 0;
            case "JUDGE": return 2;
            case "TEXT": return 3;
            default:return 4;
        }

    }
}
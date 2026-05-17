package com.atguigu.exam.service.impl;

import com.alibaba.fastjson.JSONObject;
import com.atguigu.exam.entity.AnswerRecord;
import com.atguigu.exam.entity.ExamRecord;
import com.atguigu.exam.entity.Paper;
import com.atguigu.exam.entity.Question;
import com.atguigu.exam.mapper.AnswerRecordMapper;
import com.atguigu.exam.mapper.ExamRecordMapper;
import com.atguigu.exam.service.AnswerRecordService;
import com.atguigu.exam.service.ExamService;
import com.atguigu.exam.service.PaperService;
import com.atguigu.exam.service.QwenAiService;
import com.atguigu.exam.vo.StartExamVo;
import com.atguigu.exam.vo.SubmitAnswerVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ObjectUtils;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;


/**
 * 考试服务实现类
 */
@Service
@Slf4j
public class ExamServiceImpl extends ServiceImpl<ExamRecordMapper, ExamRecord> implements ExamService {

    @Autowired
    private PaperService paperService;

    @Autowired
    private AnswerRecordMapper answerRecordMapper;

    @Autowired
    private AnswerRecordService answerRecordService;

    @Autowired
    private QwenAiService qwenAiService;


    /**
     * 创建和保存考试记录
     *
     * @param startExamVo
     * @return
     */
    @Override
    public ExamRecord saveExam(StartExamVo startExamVo) {
        //1. 检查考生当前选择的试卷是否有正在进行的考试
        LambdaQueryWrapper<ExamRecord> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(ExamRecord::getStudentName, startExamVo.getStudentName());
        //试卷 id
        queryWrapper.eq(ExamRecord::getExamId, startExamVo.getPaperId());
        queryWrapper.eq(ExamRecord::getStatus, "进行中");
        ExamRecord examRecord = getOne(queryWrapper);
        if (examRecord != null) {
            log.debug("考生：{}，在paperId:{}试卷中存在正在进行的考试记录，直接返回对应的考试记录：{}"
                    , startExamVo.getStudentName(), startExamVo.getPaperId(), examRecord);
            return examRecord;
        }
        //2. 补全考试记录对象的属性（进行中 已完成 已批阅）
        examRecord = new ExamRecord();
        examRecord.setExamId(startExamVo.getPaperId()); //试卷 ID
        examRecord.setStudentName(startExamVo.getStudentName()); //考生姓名
        examRecord.setStatus("进行中"); //考试状态
        examRecord.setStartTime(LocalDateTime.now()); //开始时间
        examRecord.setWindowSwitches(0); //窗口切换次数
        //3. 保存考试记录
        save(examRecord);
        //4. 返回考试记录
        return examRecord;

    }


    /**
     * 获取考试记录详情
     *
     * @param id
     * @return
     */
    @Override
    public ExamRecord getExamRecordDetail(Integer id) {
        //1. 根据id查询考试记录
        ExamRecord examRecord = getById(id);
        //2. 判断考试记录是否存在
        if (examRecord == null) {
            throw new RuntimeException("考试记录已经被删除，请重新开始考试!");
        }
        //3. 根据考试记录的试卷id 获取 试卷对象
        Paper paper = paperService.getPaperById(examRecord.getExamId());
        examRecord.setPaper(paper); //添加试卷对象
        //根据考试记录 id 查询对应的答题记录集合
        LambdaQueryWrapper<AnswerRecord> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(AnswerRecord::getExamRecordId, examRecord.getId());
        List<AnswerRecord> answerRecords = answerRecordMapper.selectList(queryWrapper);

        if (!ObjectUtils.isEmpty(answerRecords)) {
            //1. 按照试卷中题目的顺序给答题记录排序
            //获取试卷中题目的id集合
            List<Long> questionIds = paper.getQuestions().stream().map(Question::getId).collect(Collectors.toList());
            //根据考试记录对应题目id在 题目集合中的顺序进行排序
            answerRecords.sort((o1, o2) -> {
                int o1Index = questionIds.indexOf(o1.getQuestionId());
                int o2Index = questionIds.indexOf(o2.getQuestionId());
                return Integer.compare(o1Index, o2Index);
            });
            //2. 装入考试记录对象中
            examRecord.setAnswerRecords(answerRecords);
        }
        return examRecord;
    }

    /**
     * 提交考试记录并进行判题调用
     *
     * @param examRecordId
     * @param answers
     */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public void submitExam(Integer examRecordId, List<SubmitAnswerVo> answers) {
        // 将集合转为AnswerRecord 对象集合
        if (!ObjectUtils.isEmpty(answers)) {
            List<AnswerRecord> answerRecordList = answers.stream().map(vo -> new AnswerRecord(examRecordId, vo.getQuestionId(), vo.getUserAnswer()))
                    .collect(Collectors.toList());
            //进行 AnswerRecord 批量保存
            answerRecordService.saveBatch(answerRecordList);
        }

        //修改考试记录对象 （1.状态改成已完成（进行中 已完成 已批阅））
        ExamRecord examRecord = getById(examRecordId);
        examRecord.setEndTime(LocalDateTime.now());
        examRecord.setStatus("已完成");
        updateById(examRecord);


        //调用判题服务完成判卷
        gradeExam(examRecordId);


    }

    /**
     * 批阅考试记录
     *
     * @param examRecordId 考试记录ID
     * @return 考试记录对象
     */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public ExamRecord gradeExam(Integer examRecordId) {
        //1. 获取考生的考试信息（试卷答案，考生答案）
        ExamRecord examRecord = getExamRecordDetail(examRecordId);
        //2. 校验开始记录对应的试卷是否被删除（正确答案）
        Paper paper = examRecord.getPaper();
        if (paper == null) {
            //已经被删除了试卷
            examRecord.setStatus("已批阅");
            examRecord.setAnswers("考试对应试卷已被删除，无法判卷！");
            examRecord.setScore(0);
            updateById(examRecord);
            log.warn("考试记录对应的试卷已经被删除，无法进行判卷！");
            return examRecord;
        }
        //3. 校验提交考试是否为空（白卷）
        List<AnswerRecord> answerRecords = examRecord.getAnswerRecords();
        if (ObjectUtils.isEmpty(answerRecords)) {
            //没有答题
            examRecord.setStatus("已批阅");
            examRecord.setAnswers("考试记录为空，直接判0！");
            examRecord.setScore(0);
            updateById(examRecord);
            log.warn("id={}考试记录为空，直接判0！", examRecordId);
            return examRecord;
        }

        //4. 声明两个变量 记录正确的题目数量 以及总分数
        int correctCount = 0; //正确题目数量
        int totalScore = 0; //总分数
        //5. 将试卷中question题目集合 转为map（question Id,question）为了方便根据答题记录中的questionId快速获取题目对象
        Map<Long, Question> questionMap = paper.getQuestions().stream().collect(Collectors.toMap(Question::getId, question -> question));
        //6. 遍历答题记录，在内部进行逐一判卷，同时进行正确数量和分数累计
        for (AnswerRecord answerRecord : answerRecords) {
            //6.1 获取当前答题记录对应的正确题目
            Question question = questionMap.get(answerRecord.getQuestionId().longValue());
            // 答题记录对应题目被删除了，判断下一题
            if (question == null) {
                continue;
            }
            //6.2 获取正确答案和学生的答案
            String systemAnswer = question.getAnswer().getAnswer(); //正确答案
            String userAnswer = answerRecord.getUserAnswer(); // 学生答案
            //如果是判断题，用户提交的答案 T F 需要转化为 TRUE 和 FALSE
            if ("JUDGE".equals(question.getType())) {
                userAnswer = judgeToTrueOrFalse(userAnswer);
            }
            try {
                //1. 非简答题
                if (!"TEXT".equals(question.getType())) {
                    // 判断题 选择题 (都是字符串 判断题TRUE和FALSE，选择题 A  A，B )
                    if (userAnswer.equalsIgnoreCase(systemAnswer)) {
                        //正确
                        answerRecord.setIsCorrect(1); //0 错误 1 正确 2部分正确
                        answerRecord.setScore(question.getPaperScore().intValue()); //设置真实分数
                    } else {
                        //错误
                        answerRecord.setIsCorrect(0);//0 错误 1 正确 2部分正确
                        answerRecord.setScore(0);//设置真实分数
                    }
                } else {
                    //2. 简答题(ai)
                    String gradingPrompt = buildGradingPrompt(question, answerRecord);
                    //调用大模型
                    String result = qwenAiService.callForQwen(gradingPrompt);
                    JSONObject jsonObject = JSONObject.parseObject(result);
                    //获取ai得分
                    Integer aiScore = jsonObject.getInteger("score");
                    if (aiScore >= question.getPaperScore().intValue()){
                        //题完全正确
                        answerRecord.setScore(question.getPaperScore().intValue()); //设置真实分数
                        answerRecord.setIsCorrect(1); //0 错误 1 正确 2部分正确
                        answerRecord.setAiCorrection(jsonObject.getString("feedback")); //设置ai的批改
                    } else if (aiScore <=0 ) {
                        //完全错误 0分
                        answerRecord.setScore(0); //设置真实分数
                        answerRecord.setIsCorrect(0); //0 错误 1 正确 2部分正确
                        answerRecord.setAiCorrection(jsonObject.getString("reason"));
                    }else {
                        //部分正确
                        answerRecord.setScore(aiScore); //设置真实分数
                        answerRecord.setIsCorrect(2); //0 错误 1 正确 2部分正确
                        answerRecord.setAiCorrection(jsonObject.getString("reason"));
                    }
                }
            } catch (Exception e) {
                //判断题目错误，给0分
                answerRecord.setIsCorrect(0);
                answerRecord.setScore(0);
                answerRecord.setAiCorrection("判断过程中出错，直接0分");
            }
            //进行正确题目数量和得分累加
            totalScore += answerRecord.getScore();
            if (answerRecord.getIsCorrect() == 1) {
                correctCount++;
            }
        }
        //7. 修改每一条学生答题记录（分数 是否正确 简答题的ai评价）
        answerRecordService.updateBatchById(answerRecords); //答题记录批量更新
        //8. 调用大模型，生成ai点评给考试记录对象
        int maxScore = paper.getTotalScore().intValue();
        int percentage = maxScore > 0 ? (totalScore * 100) / maxScore : 0;
        String summaryPrompt = buildSummaryPrompt(totalScore, maxScore, paper.getQuestionCount(), correctCount, percentage);
        String summary = qwenAiService.callForQwen(summaryPrompt);
        //9. 更新考试记录对象
        examRecord.setScore(totalScore);
        examRecord.setAnswers(summary);
        examRecord.setStatus("已批阅");
        updateById(examRecord);
        //10. 返回考试记录对象
        return examRecord;
    }



    //转化判断题答案 T和F -> TRUE和FALSE
    private String judgeToTrueOrFalse(String userAnswer) {
        userAnswer = userAnswer.toUpperCase();
        switch (userAnswer) {
            case "T":
            case "正确":
            case "对":
            case "TRUE":
                return "TRUE";
            case "F":
            case "错误":
            case "错":
            case "不对":
            case "FALSE":
                return "FALSE";
            default:
                return userAnswer;

        }
    }

    // 构建AI评分提示词
    private String buildGradingPrompt(Question question, AnswerRecord answerRecord) {
        ClassPathResource resource = new ClassPathResource("ai-grading-system-prompt.txt");
        String template;
        try (InputStream inputStream = resource.getInputStream()) {
            template = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("读取AI评分提示词模板失败", e);
        }

        String prompt = template;
        prompt = prompt.replace("[具体题目内容]", question.getTitle() != null ? question.getTitle() : "");
        prompt = prompt.replace("[满分分值]", String.valueOf(question.getPaperScore().intValue()));
        String userAnswer = answerRecord.getUserAnswer();
        prompt = prompt.replace("[学生答案]", userAnswer != null && !userAnswer.isEmpty() ? userAnswer : "（未作答）");
        return prompt;
    }

    // 构建AI评价提示词
    private String buildSummaryPrompt(int totalScore, int maxScore, int questionCount, int correctCount, int percentage) {
        ClassPathResource resource = new ClassPathResource("ai-summary-system-prompt.txt");
        String template;
        try (InputStream inputStream = resource.getInputStream()) {
            template = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("读取AI汇总提示词模板失败", e);
        }

        String prompt = template;
        prompt = prompt.replace("{totalScore}", String.valueOf(totalScore));
        prompt = prompt.replace("{maxScore}", String.valueOf(maxScore));
        prompt = prompt.replace("{questionCount}", String.valueOf(questionCount));
        prompt = prompt.replace("{correctCount}", String.valueOf(correctCount));
        prompt = prompt.replace("{percentage}", String.valueOf(percentage));
        return prompt;
    }
}
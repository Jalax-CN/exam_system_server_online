package com.atguigu.exam.service.impl;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.atguigu.exam.common.CacheConstants;
import com.atguigu.exam.entity.PaperQuestion;
import com.atguigu.exam.entity.Question;
import com.atguigu.exam.entity.QuestionAnswer;
import com.atguigu.exam.entity.QuestionChoice;
import com.atguigu.exam.mapper.PaperQuestionMapper;
import com.atguigu.exam.mapper.QuestionAnswerMapper;
import com.atguigu.exam.mapper.QuestionChoiceMapper;
import com.atguigu.exam.mapper.QuestionMapper;
import com.atguigu.exam.service.QuestionService;
import com.atguigu.exam.service.QwenAiService;
import com.atguigu.exam.utils.ExcelUtil;
import com.atguigu.exam.utils.RedisUtils;
import com.atguigu.exam.vo.AiGenerateRequestVo;
import com.atguigu.exam.vo.QuestionImportVo;
import com.atguigu.exam.vo.QuestionQueryVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 题目Service实现类
 * 实现题目相关的业务逻辑
 */
@Slf4j
@Service
public class QuestionServiceImpl extends ServiceImpl<QuestionMapper, Question> implements QuestionService {

    @Autowired
    private QuestionMapper questionMapper;

    @Autowired
    private QuestionChoiceMapper questionChoiceMapper;

    @Autowired
    private QuestionAnswerMapper questionAnswerMapper;

    @Autowired
    private RedisUtils redisUtils;

    @Autowired
    private PaperQuestionMapper paperQuestionMapper;

    @Autowired
    private QwenAiService qwenAiService;


    /**
     * 分页查询题目列表 进行分步查询
     *
     * @param questionPage
     * @param questionQueryVo
     */
    @Override
    public void queryQuestionListByPage(Page<Question> questionPage, QuestionQueryVo questionQueryVo) {
        questionMapper.selectQuestionPage(questionPage, questionQueryVo);
    }

    /**
     * 分页查询题目列表 java代码进行处理
     *
     * @param questionPage
     * @param questionQueryVo
     */
    @Override
    public void queryQuestionListByStream(Page<Question> questionPage, QuestionQueryVo questionQueryVo) {
        //1. 题目单表的分页 + 动态条件查询
        LambdaQueryWrapper<Question> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(questionQueryVo.getCategoryId() != null, Question::getCategoryId, questionQueryVo.getCategoryId());
        queryWrapper.eq(!ObjectUtils.isEmpty(questionQueryVo.getDifficulty()), Question::getDifficulty, questionQueryVo.getDifficulty());
        queryWrapper.eq(!ObjectUtils.isEmpty(questionQueryVo.getType()), Question::getType, questionQueryVo.getType());
        queryWrapper.like(!ObjectUtils.isEmpty(questionQueryVo.getKeyword()), Question::getTitle, questionQueryVo.getKeyword());
        queryWrapper.orderByDesc(Question::getCreateTime);
        page(questionPage, queryWrapper);

        //简单判断
        if (ObjectUtils.isEmpty(questionPage.getRecords())) {
            log.debug("没有符合条件的题目信息，后续可以终止！返回空结果");
            return;
        }

        fullQuestionChoiceAndAnswer(questionPage.getRecords());
    }

    /**
     * 填充题目选项和答案
     *
     * @param questionList
     */
    private void fullQuestionChoiceAndAnswer(List<Question> questionList) {
        //2. 查询题目对应的所有的选项和所有的答案
        //获取所有的题目id
        List<Long> questionIds = questionList.stream().map(Question::getId).collect(Collectors.toList());
        //查询所有的选项
        LambdaQueryWrapper<QuestionChoice> questionChoiceLambdaQueryWrapper = new LambdaQueryWrapper<>();
        questionChoiceLambdaQueryWrapper.in(QuestionChoice::getQuestionId, questionIds);
        List<QuestionChoice> questionChoices = questionChoiceMapper.selectList(questionChoiceLambdaQueryWrapper);
        //查询所有的答案
        LambdaQueryWrapper<QuestionAnswer> questionAnswerLambdaQueryWrapper = new LambdaQueryWrapper<>();
        questionAnswerLambdaQueryWrapper.in(QuestionAnswer::getQuestionId, questionIds);
        List<QuestionAnswer> questionAnswers = questionAnswerMapper.selectList(questionAnswerLambdaQueryWrapper);

        //3. 题目的选项和答案集合转成map格式 map（key=>题目id , 题目对应的选项集合|题目对应的答案对象）
        //题目答案转为map
        Map<Long, QuestionAnswer> answerMap = questionAnswers.stream().collect(Collectors.toMap(QuestionAnswer::getQuestionId, a -> a));
        //题目选项转为map
        Map<Long, List<QuestionChoice>> questionChoiceMap = questionChoices.stream().collect(Collectors.groupingBy(QuestionChoice::getQuestionId));
        //4. 循环题目列表，进行题目的选项和方案赋值工作
        questionList.forEach(question -> {
            //给题目答案赋值(一定有答案)
            question.setAnswer(answerMap.get(question.getId()));
            //给题目选项赋值(只有选择题才有选项, type =CHOICE )
            if ("CHOICE".equals(question.getType())) {
                //排序:从小到大正序
                List<QuestionChoice> qc = questionChoiceMap.get(question.getId());
                if (!ObjectUtils.isEmpty(qc)) {
                    qc.sort(Comparator.comparing(QuestionChoice::getSort));
                    question.setChoices(qc);
                }

            }
        });
    }

    /**
     * 根据id查询题目信息
     * 题目+答案 + 选项
     *
     * @param id
     * @return
     */
    @Override
    public Question queryQuestionById(Long id) {

        //1. 查询题目详情对象
        Question question = getById(id);
        if (question == null) {
            throw new RuntimeException("查询的题目id不存在！id=" + id);
        }
        //2. 获取题目的答案
        QuestionAnswer questionAnswer = questionAnswerMapper.selectOne(new LambdaQueryWrapper<QuestionAnswer>().eq(QuestionAnswer::getQuestionId, id));
        question.setAnswer(questionAnswer);
        //3. 获取题目的选项(选择题才有选项)
        if ("CHOICE".equals(question.getType())) {
            List<QuestionChoice> questionChoices = questionChoiceMapper.selectList(new LambdaQueryWrapper<QuestionChoice>().eq(QuestionChoice::getQuestionId, id));
            question.setChoices(questionChoices);
        }


        //4.异步使用 redis 缓存 zset
        new Thread(() -> {
            incrementQuestionScore(question.getId());
        }).start();

        return question;
    }


    /**
     * 保存题目信息
     *
     * @param question
     */
    @Transactional(rollbackFor = Exception.class) //添加事务
    @Override
    public void saveQuestion(Question question) {
        //1. 先判断不能重复 同一个type类型下，title不能重复
        LambdaQueryWrapper<Question> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Question::getType, question.getType());
        queryWrapper.eq(Question::getTitle, question.getTitle());
        long count = count(queryWrapper);
        if (count > 0) {
            throw new RuntimeException("保存失败！该类型下，题目名称不能重复！");
        }
        //2. 保存题目信息
        save(question); //自动主键回显
        //3. 判断是否为选择题，是则根据选项的正确给答案赋值，同时将选项插入到选项表
        QuestionAnswer answer = question.getAnswer(); //获取答案对象
        answer.setQuestionId(question.getId());
        if ("CHOICE".equals(question.getType())) {
            List<QuestionChoice> questionChoices = question.getChoices();
            StringBuilder sb = new StringBuilder(); //拼接正确答案 A,D
            for (int i = 0; i < questionChoices.size(); i++) {
                QuestionChoice choice = questionChoices.get(i);
                choice.setSort(i); //0 1 2 3
                choice.setQuestionId(question.getId());
                //保存选项
                questionChoiceMapper.insert(choice);
                //答案格式 A，B    A,D
                if (choice.getIsCorrect()) {
                    if (sb.length() > 0) {
                        sb.append(",");
                    }
                    sb.append((char) ('A' + i));
                }
            }
            //通过选项个答案赋值
            answer.setAnswer(sb.toString());
        }
        //4. 完成答案数据的插入
        questionAnswerMapper.insert(answer);
    }

    /**
     * 修改题目信息
     *
     * @param question
     */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public void updateQuestion(Question question) {
        //1. 判断不能重复 同一个type类型下，title不能重复,自身除外
        LambdaQueryWrapper<Question> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(Question::getTitle, question.getTitle());
        queryWrapper.ne(Question::getId, question.getId());
        long count = count(queryWrapper);
        if (count > 0) {
            throw new RuntimeException("修改失败！该类型下，题目名称不能重复！");
        }
        //2. 进行题目信息的更新
        updateById(question);
        //3. 获取答案对象
        //答案对象有id
        QuestionAnswer answer = question.getAnswer();
        //4. 判断是否为选择题，是则删除原有选项的数据，再根据选项的正确给答案赋值，同时将选项插入到选项表
        if ("CHOICE".equals(question.getType())) {
            List<QuestionChoice> questionChoices = question.getChoices();
            //删除原有选项数据
            questionChoiceMapper.delete(new LambdaQueryWrapper<QuestionChoice>().eq(QuestionChoice::getQuestionId, question.getId()));
            //接收新的答案
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < questionChoices.size(); i++) {
                QuestionChoice choice = questionChoices.get(i);
                choice.setId(null); //设置选项id为null,逻辑删除
                choice.setCreateTime(null); //设置创建时间为null
                choice.setUpdateTime(null); //设置更新时间为null
                choice.setSort(i);
                choice.setQuestionId(question.getId());
                questionChoiceMapper.insert(choice);
                if (choice.getIsCorrect()) {
                    if (sb.length() > 0) {
                        sb.append(",");
                    }
                    sb.append((char) ('A' + i));
                }
            }
            answer.setAnswer(sb.toString());
        }
        //5. 进行答案更新
        questionAnswerMapper.updateById(answer);
    }


    /**
     * 删除题目信息
     *
     * @param id
     */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public void removeQuestion(Long id) {
        //1. 检查是否有重要数据关联 PaperQuestion
        LambdaQueryWrapper<PaperQuestion> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(PaperQuestion::getQuestionId, id);
        long count = paperQuestionMapper.selectCount(queryWrapper);
        if (count > 0) {
            throw new RuntimeException("删除失败！该题目被试卷关联，请先解除关联关系！被引用的次数为%s".formatted(count));
        }

        //2. 删除题目本身
        removeById(id);
        //3. 删除关联的子数据 选项和答案
        questionChoiceMapper.delete(new LambdaQueryWrapper<QuestionChoice>().eq(QuestionChoice::getQuestionId, id));
        questionAnswerMapper.delete(new LambdaQueryWrapper<QuestionAnswer>().eq(QuestionAnswer::getQuestionId, id));
    }

    /**
     * 查询最热门的题目列表
     *
     * @param size
     * @return
     */
    @Override
    public List<Question> queryPopularList(Integer size) {

        //定义集合存储热门题目
        List<Question> popularQuestions = new ArrayList<>();

        //1. 查询最热门的题目列表(倒序查询)
        Set<Object> popularIDs = redisUtils.zReverseRange(CacheConstants.POPULAR_QUESTIONS_KEY, 0, size - 1);
        if (!ObjectUtils.isEmpty(popularIDs)) {
            List<Long> longList = popularIDs.stream().map(id -> Long.valueOf(id.toString())).collect(Collectors.toList());
            //处理热门题目
            for (Long id : longList) {
                Question question = getById(id);
                //校验，id有，可能题目已被删除 redis与数据库不同步问题！
                if (question != null) {
                    popularQuestions.add(question);
                }
            }
        }
        //检查热门题目是否满足 size 条
        int diff = size - popularQuestions.size();
        //不满足则自己填充 最新题目
        if (diff > 0) {
            //获取最新题目 diff 个
            LambdaQueryWrapper<Question> queryWrapper = new LambdaQueryWrapper<>();
            queryWrapper.orderByDesc(Question::getCreateTime);
            //已有的id进行过滤
            List<Long> existsQuestionId = popularQuestions.stream().map(Question::getId).collect(Collectors.toList());
            queryWrapper.notIn(!ObjectUtils.isEmpty(existsQuestionId), Question::getId, existsQuestionId);
            //切割指定的diff条
            queryWrapper.last("limit " + diff);// 在 sql 语句最后，添加一段 sql
            List<Question> newQuestions = list(queryWrapper);
            popularQuestions.addAll(newQuestions); //添加最新题目
        }
        //给题目进行选项和答案
        fullQuestionChoiceAndAnswer(popularQuestions);
        return popularQuestions;
    }

    /**
     * 根据文件生成预览数据集合
     *
     * @param file
     * @return
     */
    @Override
    public List<QuestionImportVo> previewExcel(MultipartFile file) throws IOException {
        //1. 文件校验（非空 | 格式问题 xls xlsx 格式结尾）
        if (file.isEmpty()) {
            throw new RuntimeException("上传文件不能为空！");
        }
        String filename = file.getOriginalFilename();
        if (!filename.endsWith(".xls") && !filename.endsWith(".xlsx")) {
            throw new RuntimeException("上传文件格式错误！请上传xls或xlsx格式的文件！");
        }

        //2. ExcelUtil 解析file输入流 -> List<QuestionImportVo>
        List<QuestionImportVo> questionImportVoList = ExcelUtil.parseExcel(file);
        //3. 返回结果
        return questionImportVoList;
    }

    /**
     * 导入题目信息
     *
     * @param questions
     * @return
     */
    @Override
    public String importQuestions(List<QuestionImportVo> questions) {

        //1. 传入预览数据集合非空判断
        if (ObjectUtils.isEmpty(questions)) {
            return "批量导入结束，本次没有题目导入，传入数据为空";
        }
        //2. 定义服务降级的代码结构
        int successNumber = 0; //成功导入的题目数量
        for (QuestionImportVo questionImportVo : questions) {
            try {
                //3. 循环中，进行vo -> question 以及进行题目保存业务的调用
                Question question = new Question();
                //目标和源的属性名相同
                // question.setTitle(questionImportVo.getTitle());
                // question.setType(questionImportVo.getType());

                //3.1. questionImportVo -> question -> 属性  -> question对象
                //批量给相同属性赋值（questionImportVo 的属性赋值给 question）
                BeanUtils.copyProperties(questionImportVo, question);

                //3.2. (选择题) questionImportVo -> List<ChoiceImportDto> -> choice -> question 对象 -> List<QuestionChoice> choices;
                if ("CHOICE".equals(question.getType())) {
                    List<QuestionChoice> questionChoices = new ArrayList<>(questionImportVo.getChoices().size());
                    for (QuestionImportVo.ChoiceImportDto importVoChoice : questionImportVo.getChoices()) {
                        QuestionChoice questionChoice = new QuestionChoice();
                        questionChoice.setContent(importVoChoice.getContent()); //选项内容
                        questionChoice.setIsCorrect(importVoChoice.getIsCorrect()); // 是否正确
                        questionChoice.setSort(importVoChoice.getSort());// 排序
                        questionChoices.add(questionChoice); // 添加选项
                    }
                    // 选项赋值给 question 对象
                    question.setChoices(questionChoices);
                }
                //3.3. questionImportVo -> answer 和 keyword -> Answer 对象 -> question 对象 -> answer;
                QuestionAnswer questionAnswer = new QuestionAnswer();
                // 如果是判断题 questionImportVo.getKeywords() 是true或者false小写，需转化为大写
                if ("JUDGE".equals(question.getType())) {
                    questionAnswer.setAnswer(questionImportVo.getAnswer().toUpperCase());
                } else {
                    questionAnswer.setAnswer(questionImportVo.getAnswer()); //非判断题
                }
                questionAnswer.setKeywords(questionImportVo.getKeywords());
                question.setAnswer(questionAnswer);

                //4. 调用保存业务
                saveQuestion(question);
                successNumber++; //正确数量+1
            } catch (Exception e) {
                log.error("保存{}题目失败了！原因：{}", questionImportVo.getTitle(), e.getMessage());
            }
        }

        //4. 拼接返回结构: 题目批量导入接口调用结束，攻击导入x条，数据一共 x 条
        String result ="题目批量导入接口调用结束，共计导入%s条,数据共%s条".formatted(questions.size(), successNumber);
        return result;
    }


    /**
     * AI生成题目
     *
     * @param request
     * @return
     */
    @Override
    public List<QuestionImportVo> aiGenerateQuestions(AiGenerateRequestVo request) {
        // 1. 读取系统提示词模板
        ClassPathResource resource = new ClassPathResource("create-question-system-prompt.txt");
        String template;
        try (InputStream inputStream = resource.getInputStream()) {
            template = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("读取系统提示词模板失败", e);
        }

        // 2. 根据request替换占位符
        String prompt = buildPromptFromTemplate(template, request);

        // 3. 调用AI接口
        String response = qwenAiService.callForQwen(prompt);
        // 4. 进行结果的解析
        /*
            ```json
            {
                "questions": [
                    {

                        }
                ]
            }

            ```
         */
        //3.1 判定开始（···json） 和 结束 字符的位置(```)
        int startIndex = response.indexOf("```json");
        int endIndex = response.lastIndexOf("```");

        if(startIndex != -1 && endIndex != -1 && startIndex < endIndex){
            //数据结构正确 ,+7 去掉 ```json
            String resultJson = response.substring(startIndex + 7, endIndex);
            //fastjson
            JSONObject jsonObject = JSONObject.parseObject(resultJson);
            JSONArray questions = jsonObject.getJSONArray("questions");

            List<QuestionImportVo> questionImportVoList = new ArrayList<>();
            for (int i = 0; i < questions.size(); i++) {
                //循环解析内容{} => QuestionImportVo
                JSONObject itemObject = questions.getJSONObject(i);
                QuestionImportVo questionImportVo = new QuestionImportVo();
                questionImportVo.setTitle(itemObject.getString("title"));
                questionImportVo.setType(itemObject.getString("type"));
                questionImportVo.setMulti(itemObject.getBoolean("multi"));
                questionImportVo.setCategoryId(request.getCategoryId());
                questionImportVo.setDifficulty(itemObject.getString("difficulty"));
                questionImportVo.setScore(itemObject.getInteger("score"));
                questionImportVo.setAnalysis(itemObject.getString("analysis"));
                questionImportVo.setAnswer(itemObject.getString("answer"));
                // 判断是否为选择题，是则填入选择题选项
                if ("CHOICE".equals(questionImportVo.getType())){
                    // 获取选择题的选项JSONArray
                    JSONArray choices = itemObject.getJSONArray("choices");
                    List<QuestionImportVo.ChoiceImportDto> choiceImportDtoList = new ArrayList<>();
                    for (int j = 0; j < choices.size(); j++) {
                        QuestionImportVo.ChoiceImportDto choiceImportDto = new QuestionImportVo.ChoiceImportDto();
                        choiceImportDto.setContent(choices.getJSONObject(j).getString("content"));
                        choiceImportDto.setIsCorrect(choices.getJSONObject(j).getBoolean("isCorrect"));
                        choiceImportDto.setSort(choices.getJSONObject(j).getInteger("sort"));
                        choiceImportDtoList.add(choiceImportDto);  //添加选项
                    }
                    questionImportVo.setChoices(choiceImportDtoList); //设置选项
                }
                questionImportVoList.add(questionImportVo);  //添加题目
            }
            return questionImportVoList;
        }
        throw new RuntimeException("ai生成题目的结果结构错误，无法通过解析！具体数据为：%s".formatted(response));

    }

    /**
     * 根据请求参数构建提示词
     */
    private String buildPromptFromTemplate(String template, AiGenerateRequestVo request) {
        String prompt = template;
        prompt = prompt.replace("【题目数量】", String.valueOf(request.getCount()));
        prompt = prompt.replace("【题目主题】", request.getTopic());

        // 处理题目类型描述
        String typesDesc = buildTypesDescription(request.getTypes(), request.getIncludeMultiple());
        prompt = prompt.replace("【TYPE_DESC】", typesDesc);

        // 处理难度描述
        String difficultyDesc = buildDifficultyDescription(request.getDifficulty());
        prompt = prompt.replace("【DIFFICULTY_DESC】", difficultyDesc);

        // 处理额外要求
        String requirements = request.getRequirements();
        prompt = prompt.replace("【REQUIREMENTS】", StringUtils.hasText(requirements) ? requirements : "无");

        return prompt;
    }

    private String buildTypesDescription(String types, Boolean includeMultiple) {
        if (!StringUtils.hasText(types)) {
            return "选择题、判断题、简答题";
        }
        StringBuilder sb = new StringBuilder();
        boolean hasChoice = types.contains("CHOICE");
        boolean hasJudge = types.contains("JUDGE");
        boolean hasText = types.contains("TEXT");

        if (hasChoice) {
            sb.append("选择题");
            if (Boolean.TRUE.equals(includeMultiple)) {
                sb.append("(包含单选和多选)");
            } else {
                sb.append("(仅单选题)");
            }
        }
        if (hasJudge) {
            if (hasChoice) sb.append("、");
            sb.append("判断题（重要：确保正确答案和错误答案的数量大致平衡，不要全部都是正确或错误）");
        }
        if (hasText) {
            if (hasChoice || hasJudge) sb.append("、");
            sb.append("简答题");
        }
        return sb.toString();
    }

    private String buildDifficultyDescription(String difficulty) {
        if (!StringUtils.hasText(difficulty)) {
            return "简单、中等、困难";
        }
        return switch (difficulty) {
            case "EASY" -> "简单";
            case "MEDIUM" -> "中等";
            case "HARD" -> "困难";
            default -> "简单、中等、困难";
        };
    }

    /**
     * 方法 进行题目加分，在排行榜中 被异步调用
     *
     * @param questionId
     */
    private void incrementQuestionScore(Long questionId) {
        Double score = redisUtils.zIncrementScore(CacheConstants.POPULAR_QUESTIONS_KEY, questionId, 1);
        log.debug("完成id={}的热榜分数累计，累计后的分数为：{}", questionId, score);
    }
}
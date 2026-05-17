package com.atguigu.exam.service.impl;

import com.atguigu.exam.entity.AnswerRecord;
import com.atguigu.exam.entity.ExamRecord;
import com.atguigu.exam.entity.Paper;
import com.atguigu.exam.mapper.AnswerRecordMapper;
import com.atguigu.exam.mapper.ExamRecordMapper;
import com.atguigu.exam.service.AnswerRecordService;
import com.atguigu.exam.service.ExamRecordService;
import com.atguigu.exam.service.PaperService;
import com.atguigu.exam.vo.ExamRankingVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.CrossOrigin;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 考试记录Service实现类
 * 实现考试记录相关的业务逻辑
 */
@Service
@Slf4j

public class ExamRecordServiceImpl extends ServiceImpl<ExamRecordMapper, ExamRecord> implements ExamRecordService {

    @Autowired
    private PaperService paperService;

    @Autowired
    private AnswerRecordMapper answerRecordMapper;

    @Autowired
    private ExamRecordMapper examRecordMapper;

    /**
     * 分页查询考试记录
     *
     * @param examRecordPage 分页参数
     * @param studentName    考生姓名
     * @param status         考试状态
     * @param startDate      开始时间
     * @param endDate        结束时间
     */
    @Override
    public void pageExamRecords(Page<ExamRecord> examRecordPage, String studentName, Integer status, String startDate, String endDate) {
        //1. 正常进行考试记录的分页查询（多条件，动态条件）
        LambdaQueryWrapper<ExamRecord> queryWrapper = new LambdaQueryWrapper();
        queryWrapper.like(!ObjectUtils.isEmpty(studentName), ExamRecord::getStudentName, studentName);
        if (!ObjectUtils.isEmpty(status)) {
            String strStatus = switch (status) {
                case 0 -> "进行中";
                case 1 -> "已完成";
                case 2 -> "已批阅";
                default -> null;
            };
            queryWrapper.eq(ExamRecord::getStatus, strStatus);
        }
        // 添加时间条件
        queryWrapper.ge(!ObjectUtils.isEmpty(startDate), ExamRecord::getCreateTime, startDate);
        queryWrapper.le(!ObjectUtils.isEmpty(endDate), ExamRecord::getCreateTime, endDate);
        // 对考试记录的单表进行分页查询
        page(examRecordPage, queryWrapper);
        //2. 查询考试记录下的所有试卷对象
        if (!ObjectUtils.isEmpty(examRecordPage.getRecords())) {
            log.debug("考试记录为空，没有必要继续查询对应的试卷信息！");
            return;
        }
        List<Integer> paperIds = examRecordPage.getRecords().stream().map(ExamRecord::getExamId).collect(Collectors.toList());
        List<Paper> papers = paperService.listByIds(paperIds);
        Map<Long, Paper> paperMap = papers.stream().collect(Collectors.toMap(Paper::getId, paper -> paper));
        //3. 将试卷对象设置到考试记录对象中
        examRecordPage.getRecords().forEach(e -> e.setPaper(paperMap.get(e.getExamId().longValue())));
    }

    /**
     * 删除考试记录
     *
     * @param id 考试记录ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeExamRecordById(Integer id) {
        //1.  前置校验 进行中不能删除
        ExamRecord examRecord = getById(id);
        if (examRecord == null) {
            log.debug("id={}考试记录已经被先删除了！", id);
            return;
        }
        if ("进行中".equals(examRecord.getStatus())) {
            log.debug("id={}考试记录正在考试中，不能删除！", id);
            throw new RuntimeException("id=%s的考试记录正在考试中，不能删除！".formatted(id));
        }
        //2. 删除考试记录
        removeById(id);
        //3. 删除子数据
        answerRecordMapper.delete(new LambdaQueryWrapper<AnswerRecord>().eq(AnswerRecord::getExamRecordId, id));
    }

    /**
     * 查询考试记录排行榜
     *
     * @param paperId 试卷ID
     * @param limit   排行榜数量
     */
    @Override
    public List<ExamRankingVO> rankList(Integer paperId, Integer limit) {
        List<ExamRankingVO> rankingVOS = examRecordMapper.queryRank(paperId, limit);
        return rankingVOS;
    }
}
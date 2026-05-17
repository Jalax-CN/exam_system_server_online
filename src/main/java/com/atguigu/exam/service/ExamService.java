package com.atguigu.exam.service;

import com.atguigu.exam.entity.ExamRecord;
import com.atguigu.exam.vo.StartExamVo;
import com.atguigu.exam.vo.SubmitAnswerVo;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * 考试服务接口
 */
public interface ExamService extends IService<ExamRecord> {

    /**
     * 创建和保存考试记录
     * @param startExamVo
     * @return
     */
    ExamRecord saveExam(StartExamVo startExamVo);

    /**
     * 根据 id 获取考试记录详情
     * @param id
     * @return
     */
    ExamRecord getExamRecordDetail(Integer id);

    /**
     * 提交考试记录
     * @param examRecordId
     * @param answers
     */
    void submitExam(Integer examRecordId, List<SubmitAnswerVo> answers);


    /**
     * 批改考试记录
     * @param examRecordId
     * @return
     */
    ExamRecord gradeExam(Integer examRecordId);
}
 
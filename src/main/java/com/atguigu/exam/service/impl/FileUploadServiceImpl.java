package com.atguigu.exam.service.impl;

import com.atguigu.exam.config.properties.MinioProperties;
import com.atguigu.exam.service.FileUploadService;
import io.minio.*;
import io.minio.errors.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.UUID;

/**
 * projectName: com.atguigu.exam.service.impl
 * <p>
 * description:
 */
@Service
@Slf4j
public class FileUploadServiceImpl implements FileUploadService {

    @Autowired
    private MinioClient minioClient;

    @Autowired
    private MinioProperties minioProperties;

    @Override
    public String uploadFile(String folder, MultipartFile file) throws ServerException, InsufficientDataException, ErrorResponseException, IOException, NoSuchAlgorithmException, InvalidKeyException, InvalidResponseException, XmlParserException, InternalException {
        //1. 连接minio客户端

        //2. 判断桶是否存在
        boolean bucketExists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(minioProperties.getBucketName()).build());
        //3. 不存在创建桶，并且设计访问权限
        if (!bucketExists) {
            //设置桶权限
            String policy = """
                    {
                        "Version": "2012-10-17",
                        "Statement": [
                            {
                                "Effect": "Allow",
                                "Principal": {
                                    "AWS": [
                                        "*"
                                    ]
                                },
                                "Action": [
                                    "s3:GetObject"
                                ],
                                "Resource": [
                                    "arn:aws:s3:::%s/*"
                                ]
                            }
                        ]
                    }
                    """.formatted(minioProperties.getBucketName());
            //创建桶
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(minioProperties.getBucketName()).build());
            //设置桶权限
            minioClient.setBucketPolicy(SetBucketPolicyArgs.builder().bucket(minioProperties.getBucketName()).config(policy).build());
        }

        //4. 上传文件

        //4.1 创建文件夹,使用UUID防止重复
        //4.2 日期 banners/日期/uuid_文件名
        String objectName =folder + "/"+new SimpleDateFormat("yyyyMMdd").format(new Date()) +UUID.randomUUID().toString().replaceAll("-","") + file.getOriginalFilename();

        minioClient.putObject(PutObjectArgs.builder()
                .bucket(minioProperties.getBucketName())
                .contentType(file.getContentType())
                .object(objectName)
                //stream上传文件的输入流的数据
                // 参数1：文件输入流 ，输入2：上传文件字节大小，输入3：是否切割文件，转化多线程上传,-1为智能切割
                .stream(file.getInputStream(), file.getSize(), -1)
                .build());
        //5. 拼接回显地址
        String url = String.join("/", minioProperties.getEndPoint(), minioProperties.getBucketName(), objectName);
        log.info("文件上传成功，回显地址为:{}",url);
        return url;
    }
}

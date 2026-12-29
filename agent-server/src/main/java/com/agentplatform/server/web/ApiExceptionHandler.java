package com.agentplatform.server.web;

import com.agentplatform.core.workflow.InvalidRunStateException;
import com.agentplatform.core.workflow.RunNotFoundException;
import com.agentplatform.core.workflow.WorkflowNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** 统一异常响应：400 参数错误、404 资源不存在、409 状态冲突、500 未预期异常。 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException e) {
        return Map.of("error", e.getMessage() == null ? "请求参数错误" : e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleUnreadable(HttpMessageNotReadableException e) {
        return Map.of("error", "请求体不是合法 JSON");
    }

    @ExceptionHandler({RunNotFoundException.class, WorkflowNotFoundException.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> handleNotFound(RuntimeException e) {
        return Map.of("error", e.getMessage() == null ? "资源不存在" : e.getMessage());
    }

    @ExceptionHandler(InvalidRunStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> handleConflict(InvalidRunStateException e) {
        return Map.of("error", e.getMessage() == null ? "当前状态不允许该操作" : e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, String> handleUnexpected(Exception e) {
        log.error("未预期的服务异常", e);
        return Map.of("error", "服务内部错误，请查看服务端日志");
    }
}

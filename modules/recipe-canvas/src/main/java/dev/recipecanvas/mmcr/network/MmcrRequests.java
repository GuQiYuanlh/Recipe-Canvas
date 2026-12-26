package dev.recipecanvas.mmcr.network;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

final class MmcrRequests {
    private static final long TIMEOUT = Duration.ofSeconds(30).toNanos();
    private static final class Request {
        final long started;
        final boolean save;
        MmcrResultPayload result;
        MmcrResultPayload receipt;

        Request(long started, boolean save) {
            this.started = started;
            this.save = save;
        }
    }

    private final Map<Long, Request> requests = new LinkedHashMap<>();
    private long sequence;
    private long committing;
    private MmcrResultPayload lateReceipt;

    synchronized String saveRestriction() {
        if (committing != 0) return "上次事务仍在提交，请等待完成并重新读取";
        if (lateReceipt == null) return "";
        var receipt = lateReceipt;
        lateReceipt = null;
        return receipt.success() ? "上次超时事务已返回成功，未重复提交。请核对文件历史并重新读取"
                : "上次超时事务失败，未再次提交，请重新预览：" + receipt.message();
    }

    synchronized long start(boolean save, long now) {
        if (requests.size() >= 128) {
            var oldest = requests.keySet().stream().filter(id -> id != committing).findFirst().orElseThrow();
            requests.remove(oldest);
        }
        requests.put(++sequence, new Request(now, save));
        return sequence;
    }

    synchronized boolean beginCommit(long id, long now) {
        var request = requests.get(id);
        if (committing != 0 || request == null || !request.save || request.result != null || request.receipt != null
                || now - request.started >= TIMEOUT) return false;
        committing = id;
        return true;
    }

    synchronized void receive(MmcrResultPayload result, boolean receipt) {
        var request = requests.get(result.requestId());
        if (receipt && committing != 0 && committing == result.requestId()) {
            committing = 0;
            if (request == null) lateReceipt = result;
        }
        if (request == null) return;
        if (!receipt && request.result == null) request.result = result;
        else if (receipt && request.save && request.receipt == null) request.receipt = result;
    }

    synchronized MmcrResultPayload take(long id, long now) {
        var request = requests.get(id);
        if (request == null) return new MmcrResultPayload(false, "请求已失效，请重新读取", "", id);
        if (request.result == null && now - request.started < TIMEOUT) return null;
        requests.remove(id);
        if (committing == id) return new MmcrResultPayload(false,
                "事务仍在提交，暂不可再次保存。请等待完成后核对文件历史并重新读取", "", id);
        if (request.result != null) return request.result;
        if (request.receipt != null) return request.receipt;
        return new MmcrResultPayload(false, request.save
                ? "保存超时，尚未取得事务回执。请核对文件历史和原文件，勿直接重复保存"
                : "请求超时，请重新读取", "", id);
    }

    synchronized void clear() { requests.clear(); committing = 0; lateReceipt = null; }
}

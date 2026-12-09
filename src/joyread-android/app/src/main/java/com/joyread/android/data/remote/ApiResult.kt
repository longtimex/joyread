package com.joyread.android.data.remote

import org.json.JSONObject
import retrofit2.HttpException
import java.io.IOException

/**
 * 统一的接口调用结果（3.4「统一错误处理」）。
 *
 * 以前每个接口各自 catch 一把 Exception，导致「密码错了」「账号被锁」「邮箱已注册」
 * 全都被提示成「无法连接云端服务器」。这里把网络异常和服务端业务错误彻底分开，
 * ViewModel 只需要针对四种情况各写一条分支。
 */
sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>

    /** 服务端明确返回的业务错误（带自己的错误码，可给出精确提示）。 */
    data class BizError(val code: Int, val message: String) : ApiResult<Nothing>

    /** access token 与 refresh token 都失效，需要重新登录。 */
    data object AuthExpired : ApiResult<Nothing>

    /** 断网、DNS 失败、超时等本地网络问题。 */
    data class NetworkError(val throwable: Throwable) : ApiResult<Nothing>
}

/** 服务端错误码（与 joyread-server 的 ErrorCode 保持一致）。 */
object ApiErrorCode {
    const val OK = 200
    const val TOKEN_EXPIRED = 40101
    const val DEVICE_REVOKED = 40102
    const val ACCOUNT_LOCKED = 40103
    const val INVALID_CREDENTIALS = 40104
    const val ACCOUNT_BANNED = 40302
    const val AI_QUOTA_EXCEEDED = 40305
    const val DUPLICATE_EMAIL = 40902
    const val AI_SERVICE_UNAVAILABLE = 50301
}

/**
 * 包装一次 Retrofit 调用，把 HttpException 的错误体解析成业务错误码。
 * 服务端错误响应形如 {"code":40104,"message":"邮箱或密码错误","data":null,...}。
 */
suspend fun <T> safeApiCall(block: suspend () -> ApiEnvelope<T>): ApiResult<T> = try {
    val envelope = block()
    val data = envelope.data
    if (envelope.code == ApiErrorCode.OK && data != null) {
        ApiResult.Success(data)
    } else {
        ApiResult.BizError(envelope.code, envelope.message)
    }
} catch (e: HttpException) {
    val (code, message) = parseErrorBody(e)
    when (code) {
        // 注意：HTTP 401 既可能是令牌过期，也可能是「密码错误」(40104)，必须按业务码区分
        ApiErrorCode.TOKEN_EXPIRED, ApiErrorCode.DEVICE_REVOKED -> ApiResult.AuthExpired
        else -> ApiResult.BizError(code, message)
    }
} catch (e: IOException) {
    ApiResult.NetworkError(e)
} catch (e: Exception) {
    ApiResult.NetworkError(e)
}

private fun parseErrorBody(e: HttpException): Pair<Int, String> {
    val raw = try {
        e.response()?.errorBody()?.string().orEmpty()
    } catch (_: Exception) {
        ""
    }
    if (raw.isNotBlank()) {
        try {
            val json = JSONObject(raw)
            val code = json.optInt("code", 0)
            val message = json.optString("message").orEmpty()
            if (code > 0) {
                return code to message.ifBlank { "请求未被接受（错误码 $code）" }
            }
        } catch (_: Exception) {
            // 不是 JSON（例如网关返回的 HTML 错误页），退化成 HTTP 状态码
        }
    }
    return e.code() to "服务器返回错误（HTTP ${e.code()}）"
}

/**
 * 把业务错误码翻译成用户能看懂、并且知道下一步做什么的提示（3.4 的错误码对照表）。
 */
object ApiErrorMessages {

    fun forAuth(code: Int, fallback: String): String = when (code) {
        ApiErrorCode.INVALID_CREDENTIALS -> "邮箱或密码不正确"
        ApiErrorCode.ACCOUNT_LOCKED -> "密码错误次数过多，请 15 分钟后再试"
        ApiErrorCode.DUPLICATE_EMAIL -> "这个邮箱已经注册过了，请直接登录"
        ApiErrorCode.ACCOUNT_BANNED -> "该账号已被封禁，请联系管理员"
        ApiErrorCode.TOKEN_EXPIRED, ApiErrorCode.DEVICE_REVOKED -> "登录已过期，请重新登录（本机数据不受影响）"
        40001 -> "请检查邮箱格式与密码：8–32 位，需同时包含字母和数字"
        else -> fallback.ifBlank { "操作未成功，请稍后再试" }
    }

    fun forAi(code: Int, fallback: String): String = when (code) {
        ApiErrorCode.AI_QUOTA_EXCEEDED -> "今天的 AI 提问次数用完了，明天 0 点恢复"
        ApiErrorCode.AI_SERVICE_UNAVAILABLE -> "AI 暂时不可用，本次不扣次数，请稍后重试"
        ApiErrorCode.TOKEN_EXPIRED, ApiErrorCode.DEVICE_REVOKED -> "登录已过期，请重新登录"
        else -> fallback.ifBlank { "AI 服务暂时不可用" }
    }

    fun forSync(code: Int, fallback: String): String = when (code) {
        ApiErrorCode.TOKEN_EXPIRED, ApiErrorCode.DEVICE_REVOKED -> "登录已过期，改动仍保存在本机"
        else -> fallback.ifBlank { "同步未完成（错误码 $code）" }
    }
}

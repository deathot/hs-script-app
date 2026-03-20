package club.xiaojiawei.hsscript.listener.log

import club.xiaojiawei.hsscript.bean.DiskLogFile
import club.xiaojiawei.hsscript.bean.MemoryLogFile
import club.xiaojiawei.hsscript.dll.LogReader
import club.xiaojiawei.hsscript.enums.GameLogModeEnum
import club.xiaojiawei.hsscript.interfaces.LogFile
import club.xiaojiawei.hsscript.interfaces.closer.ScheduledCloser
import club.xiaojiawei.hsscript.listener.WorkTimeListener
import club.xiaojiawei.hsscript.status.PauseStatus
import club.xiaojiawei.hsscript.status.ScriptStatus
import club.xiaojiawei.hsscript.status.TaskManager
import club.xiaojiawei.hsscript.utils.FileUtil
import club.xiaojiawei.hsscript.utils.GameUtil
import club.xiaojiawei.hsscriptbase.config.LISTEN_LOG_THREAD_POOL
import club.xiaojiawei.hsscriptbase.config.log
import club.xiaojiawei.hsscriptbase.util.isFalse
import java.io.File
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 在 [LogListenerConfig.logListener] 添加新的LogListener
 * @author 肖嘉威
 * @date 2023/9/20 16:54
 */
abstract class AbstractLogListener(
    protected var logFileName: String,
    protected var listenInitialDelay: Long,
    protected var listenPeriod: Long,
    protected var listenTimeUnit: TimeUnit
) : ScheduledCloser {

    init {
        TaskManager.addTask(this)
    }

    var logFile: LogFile? = null
        private set

    private var logScheduledFuture: ScheduledFuture<*>? = null

    var nextLogListener: AbstractLogListener? = null

    fun setNextLogListener(nextLogListener: AbstractLogListener): AbstractLogListener {
        return nextLogListener.also { this.nextLogListener = it }
    }

    protected abstract fun dealOldLog()

    protected abstract fun dealNewLog()

    private fun listenNextListener() {
        nextLogListener?.listen()
    }
/*
    private fun waitLogCreated(maxWaitMillisTime: Long = 15_000): LogFile? {
        val os = System.getProperty("os.name").lowercase()
        val isMac = os.contains("mac")
        doWhileBlock@ do {
            val start = System.currentTimeMillis()
            if (ScriptStatus.gameLogMode === GameLogModeEnum.DISK) {
                log.info { "等待创建【${logFileName}】日志" }
                var latestLogDir = if (os.contains("mac")) {
                    File(System.getProperty("user.home") + "/Library/Logs/Blizzard/Hearthstone")
                } else {
                    GameUtil.getLatestLogDir()
                }
//                var latestLogDir = GameUtil.getLatestLogDir()

                while (true) {
                    latestLogDir?.listFiles()?.let {
                        for (file in it) {
                            if (FileUtil.isFileLocked(file.absolutePath)) {
                                val createLogFile = createLogFile(latestLogDir)
                                log.info { "已创建游戏【${logFileName}】日志, $createLogFile" }
                                return DiskLogFile(createLogFile.absolutePath)
                            }
                        }
                    }
                    if (PauseStatus.isPause) {
                        break@doWhileBlock
                    }
                    if (System.currentTimeMillis() - start > maxWaitMillisTime) {
                        break@doWhileBlock
                    }
                    Thread.sleep(50)
                    latestLogDir = GameUtil.getLatestLogDir()
                }
            } else if (ScriptStatus.gameLogMode === GameLogModeEnum.MEMORY) {
                log.info { "等待创建游戏【${logFileName}】日志缓冲区" }
                if (!LogReader.nativeInit()){
                    log.error { "日志读取器初始化失败" }
                    break@doWhileBlock
                }
                while (!LogReader.existChannel(logFileName)) {
                    if (PauseStatus.isPause) {
                        break@doWhileBlock
                    }
                    if (System.currentTimeMillis() - start > maxWaitMillisTime) {
                        break@doWhileBlock
                    }
                    Thread.sleep(50)
                }
                log.info { "已创建游戏【${logFileName}】日志缓冲区" }
                return MemoryLogFile(logFileName)
            } else {
                log.error { "不支持的日志模式: ${ScriptStatus.gameLogMode}" }
            }
        } while (false)
        return null
    }
*/
//  增加macos逻辑, win不变
    private fun waitLogCreated(maxWaitMillisTime: Long = 15_000): LogFile? {
        val os = System.getProperty("os.name").lowercase()
        val isMac = os.contains("mac")

        doWhileBlock@ do {
            val start = System.currentTimeMillis()
            if (ScriptStatus.gameLogMode === GameLogModeEnum.DISK) {
                log.info { "等待创建【${logFileName}】日志" }
                
                // --- Mac 动态路径适配开始 ---
                val latestLogDir = if (isMac) {
                    val installLogsDir = File("/Applications/Hearthstone/Logs")
                    
                    // 核心：找到 Logs 目录下名字最像 Hearthstone_ 开头，且修改时间最新的文件夹
                    val newestSubDir = installLogsDir.listFiles { file -> 
                        file.isDirectory && file.name.startsWith("Hearthstone_") 
                    }?.maxByOrNull { it.lastModified() }
                    
                    // 如果找到了那个带时间戳的文件夹就进去，找不到就退回根目录
                    newestSubDir ?: installLogsDir
                } else {
                    GameUtil.getLatestLogDir()
                }
                log.info { "【DEBUG】脚本当前锁定的日志目录是: ${latestLogDir?.absolutePath}" }
                // --- Mac 动态路径适配结束 ---

                if (latestLogDir == null || !latestLogDir.exists()) {
                    log.error { "无法定位游戏日志目录: ${latestLogDir?.absolutePath}" }
                    break@doWhileBlock
                }

                if (isMac) {
                    val logFile = latestLogDir.resolve(logFileName)
                    if (!logFile.exists()) {
                        try {
                            logFile.createNewFile()
                        } catch (e: Exception) {
                            log.error { "创建 Mac 占位日志失败: ${e.message}" }
                        }
                    }
                    log.info { "Mac 环境：追踪到最新日志目录 -> ${latestLogDir.absolutePath}" }

                    // 先正常创建对象
                    val diskLog = DiskLogFile(logFile.absolutePath)
                    
                    // 核心修正：如果是卡组日志，强制把读取位置重置为 0
                    if (logFileName.contains("Decks", ignoreCase = true)) {
                        log.info { "【强制扫描】重置指针至文件开头，读取已存在的卡组数据..." }
                        diskLog.seek(0) // 强制从头开始读
                    }
                    
                    return diskLog
                }

                // Windows 逻辑保持不变
                while (true) {
                    latestLogDir.listFiles()?.let { files ->
                        for (file in files) {
                            if (FileUtil.isFileLocked(file.absolutePath)) {
                                val createLogFile = createLogFile(latestLogDir)
                                log.info { "已定位游戏【${logFileName}】日志, $createLogFile" }
                                return DiskLogFile(createLogFile.absolutePath)
                            }
                        }
                    }
                    if (PauseStatus.isPause || System.currentTimeMillis() - start > maxWaitMillisTime) {
                        break@doWhileBlock
                    }
                    Thread.sleep(100)
                }
            } else if (ScriptStatus.gameLogMode === GameLogModeEnum.MEMORY) {
                // ... (Memory 模式部分)
                log.info { "等待创建游戏【${logFileName}】日志缓冲区" }
                if (!LogReader.nativeInit()){
                    log.error { "日志读取器初始化失败" }
                    break@doWhileBlock
                }
                while (!LogReader.existChannel(logFileName)) {
                    if (PauseStatus.isPause || System.currentTimeMillis() - start > maxWaitMillisTime) break@doWhileBlock
                    Thread.sleep(50)
                }
                log.info { "已创建游戏【${logFileName}】日志缓冲区" }
                return MemoryLogFile(logFileName)
            }
        } while (false)
        return null
    }

    fun listen() {
        synchronized(this) {
            logScheduledFuture?.let {
                if (!it.isDone) {
                    log.warn { logFileName + "正在被监听，无法再次被监听" }
                    listenNextListener()
                    return
                }
            }
            closeLogFile()
            val waitLogFile = waitLogCreated()
            if (waitLogFile == null){
                log.error { "$logFileName 日志创建失败" }
                PauseStatus.isPause = true
                return
            }else{
                logFile = waitLogFile
            }
            log.info { "开始监听日志: $logFileName" }
            try {
                dealOldLog()
            } catch (e: Exception) {
                log.error(e) {}
                return
            }
            logScheduledFuture = LISTEN_LOG_THREAD_POOL.scheduleWithFixedDelay({
                if (PauseStatus.isPause || !WorkTimeListener.working) {
                    stopAll()
                } else {
                    try {
                        dealNewLog()
                    } catch (e: InterruptedException) {
                        log.warn(e) { logFileName + "监听中断" }
                    } catch (e: Exception) {
                        log.error(e) { logFileName + "监听发生错误" }
                    }
                }
            }, listenInitialDelay, listenPeriod, listenTimeUnit)
            listenNextListener()
        }
    }

    private fun createLogFile(logPath: File): File {
        val logFile = logPath.resolve(logFileName)
        logFile.createNewFile()
        return logFile
    }

    private fun closeLogFile() {
        synchronized(this) {
            logFile?.let {
                it.close()
                logFile = null
            }
        }
    }

    private fun closeLogListener() {
        synchronized(this) {
            logScheduledFuture?.let {
                it.isDone.isFalse {
                    it.cancel(true)
                }
            }
        }
    }

    override fun stopAll() {
        closeLogListener()
    }

}

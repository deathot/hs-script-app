package club.xiaojiawei.hsscript.bean

import club.xiaojiawei.hsscript.consts.GameRationConst
import club.xiaojiawei.hsscript.controller.javafx.GameWindowModalController
import club.xiaojiawei.hsscript.enums.WindowEnum
import club.xiaojiawei.hsscript.status.ScriptStatus
import club.xiaojiawei.hsscript.status.ScriptStatus.GAME_RECT
import club.xiaojiawei.hsscript.utils.GameUtil
import club.xiaojiawei.hsscript.utils.SystemUtil
import club.xiaojiawei.hsscript.utils.WindowUtil
import club.xiaojiawei.hsscript.utils.runUI
import club.xiaojiawei.hsscriptbase.util.RandomUtil
import java.awt.Point
import java.util.function.Consumer
import club.xiaojiawei.hsscript.utils.isWindows
import club.xiaojiawei.hsscriptbase.config.log
/**
 * @author 肖嘉威 xjw580@qq.com
 * @date 2024/8/28 15:15
 */
data class GameRect(
    val left: Double,// [-0.5,0.5]
    val right: Double,// [-0.5,0.5]
    val top: Double,// [-0.5,0.5]
    val bottom: Double,// [-0.5,0.5]
) {

    fun getClickPos(): Point {
        val (x, y, width, height) = getRelativeRect()
        val pointX: Int = RandomUtil.getRandom(x.toInt(), (x + width).toInt())
        val pointY: Int = RandomUtil.getRandom(y.toInt(), (y + height).toInt())
        return Point(pointX, pointY)
    }

    fun getRelativeRect(): Rect {
        val realH: Int = GAME_RECT.bottom - GAME_RECT.top
        val usableH = realH
        val realW: Int = GAME_RECT.right - GAME_RECT.left
        val usableW = (realH * GameRationConst.GAME_WINDOW_CONTENT_WIDTH_HEIGHT_RATIO).toInt()
        val middleX = realW shr 1
        val middleY = realH shr 1
        return Rect(
            middleX + left * usableW,
            middleY + top * usableH,
            (right - left) * usableW,
            (bottom - top) * usableH
        )
    }


    private fun cancel() {
        GameUtil.cancelAction()
        SystemUtil.delayTiny()
    }

    fun isValid(): Boolean = this != INVALID

    fun isInvalid(): Boolean = this == INVALID

    fun showControlPos(gameRect: GameRect = this) {
        if (ScriptStatus.testMode) return
        WindowUtil.getStage(WindowEnum.GAME_WINDOW_CONTROL_MODAL)?.let {
            if (it.isShowing) {
                val controller = WindowUtil.getController(WindowEnum.GAME_WINDOW_CONTROL_MODAL)
                if (controller is GameWindowModalController) {
                    runUI {
                        if (controller.gameRectSize() > 3) {
                            controller.removeFirstGameRect()
                        }
                        controller.drawGameRect(gameRect)
                    }
                }
            }
        }
    }

    /**
     * @param isCancel 执行前先右键取消
     */
    fun lClick(isCancel: Boolean = true) {
        // 跳过macos逻辑, 原逻辑不变
        if (isCancel) {
            if (isWindows()) {
                cancel() 
            } else {
                log.info { "Mac 环境暂不执行右键取消" }
            }
        }

        if (!isWindows()) {
            SystemUtil.updateGameRectForMac()
        }

        showControlPos()

        val pos = getClickPos() 
        if (isWindows()) {
            GameUtil.leftButtonClick(pos)
        } else {
            // 1. 获取当前按钮对象的名称标识
            val actionName = this.toString().split("@")[0]
            
            // 2. 使用 log.info 记录意图和计算出的原始坐标
            log.info { "Mac 触发点击准备 | 目标区域: $actionName | 计算坐标: (${pos.x.toInt()}, ${pos.y.toInt()})" }
            
            // 3. 执行物理点击
            SystemUtil.mouseClick(pos.x.toInt(), pos.y.toInt(), "点击区域: $actionName")
        }
    }
/*
    fun rClick() {
        showControlPos()
        GameUtil.rightButtonClick(getClickPos())
    }
*/
    fun rClick() {
        showControlPos()
        val pos = getClickPos()
        if (isWindows()) {
            GameUtil.rightButtonClick(pos)
        } else {
            // macos暂时跳过
            log.info { "macOS 右键点击: $pos" }
        }
    }

    fun lClickMoveLClick(
        endRect: GameRect?,
        isCancel: Boolean = true,
    ) {
        if (endRect == null) {
            return
        }
        if (isCancel) cancel()
        val startPos = getClickPos()
        val endPos = endRect.getClickPos()
        showControlPos()
        GameUtil.leftButtonClick(startPos)
        SystemUtil.delay(80, 140)
        GameUtil.moveMouse(startPos, endPos)
        SystemUtil.delay(60, 120)
        showControlPos(endRect)
        GameUtil.leftButtonClick(endPos)
    }

    fun move() {
        GameUtil.moveMouse(getClickPos())
    }

    fun move(endRect: GameRect?) {
        if (endRect == null) {
            move()
        } else {
            GameUtil.moveMouse(getClickPos(), endRect.getClickPos())
        }
    }

    fun buildAction(): GameRectAction = GameRectAction(this)

    class GameRectAction(
        private val rect: GameRect,
    ) {
        private val runnableList: MutableList<Runnable?> = mutableListOf()

        private var lastRect: GameRect? = null

        fun clear(): GameRectAction {
            runnableList.clear()
            lastRect = null
            return this
        }

        fun exec(): GameRectAction {
            runnableList.forEach(Consumer { obj: Runnable? -> obj!!.run() })
            return this
        }

        fun lClick(): GameRectAction {
            runnableList.add(Runnable { rect.lClick() })
            return this
        }

        fun lClick(rect: GameRect?): GameRectAction {
            runnableList.add(
                Runnable {
                    if (rect == null) {
                        if (lastRect != null) {
                            lastRect!!.lClick()
                        }
                    } else {
                        rect.lClick()
                        lastRect = rect
                    }
                },
            )
            return this
        }

        fun rClick(): GameRectAction {
            runnableList.add(Runnable { rect.rClick() })
            return this
        }

        fun rClick(rect: GameRect?): GameRectAction {
            runnableList.add(
                Runnable {
                    if (rect == null) {
                        if (lastRect != null) {
                            lastRect!!.rClick()
                        }
                    } else {
                        rect.rClick()
                        lastRect = rect
                    }
                },
            )
            return this
        }

        fun move(): GameRectAction {
            runnableList.add(Runnable { rect.move() })
            return this
        }

        fun move(endRect: GameRect?): GameRectAction {
            runnableList.add(Runnable { rect.move(endRect) })
            return this
        }
    }

    companion object {
        val INVALID: GameRect = GameRect(0.0, 0.0, 0.0, 0.0)
    }
}

data class Rect(val x: Double, val y: Double, val width: Double, val height: Double)
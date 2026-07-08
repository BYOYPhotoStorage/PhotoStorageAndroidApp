package com.hriyaan.photostorage.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs

class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val baseMatrix = Matrix()
    private val zoomMatrix = Matrix()
    private val finalMatrix = Matrix()
    private val displayRect = RectF()

    private val scaleDetector = ScaleGestureDetector(context, ScaleListener())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var currentScale = MIN_SCALE
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var activePointerId = INVALID_POINTER_ID
    private var isDragging = false

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        updateBaseMatrix()
    }

    override fun setImageResource(resId: Int) {
        super.setImageResource(resId)
        updateBaseMatrix()
    }

    override fun setImageURI(uri: android.net.Uri?) {
        super.setImageURI(uri)
        updateBaseMatrix()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBaseMatrix()
    }

    fun reset() {
        zoomMatrix.reset()
        currentScale = MIN_SCALE
        applyMatrix()
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastTouchX = event.getX(0)
                lastTouchY = event.getY(0)
                isDragging = false
                if (currentScale > MIN_SCALE + EPSILON) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (currentScale > MIN_SCALE + EPSILON) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex < 0) return true

                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                val dx = x - lastTouchX
                val dy = y - lastTouchY

                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                }

                if (isDragging && !scaleDetector.isInProgress && currentScale > MIN_SCALE + EPSILON) {
                    val canMoveX = canMoveHorizontally(dx)
                    val canMoveY = displayRect.height() > height + EPSILON

                    if (canMoveX || canMoveY) {
                        zoomMatrix.postTranslate(dx, dy)
                        constrainPan()
                        applyMatrix()
                    }

                    parent?.requestDisallowInterceptTouchEvent(canMoveX)
                }

                lastTouchX = x
                lastTouchY = y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                if (event.getPointerId(pointerIndex) == activePointerId) {
                    val newPointerIndex = if (pointerIndex == 0) 1 else 0
                    activePointerId = event.getPointerId(newPointerIndex)
                    lastTouchX = event.getX(newPointerIndex)
                    lastTouchY = event.getY(newPointerIndex)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = INVALID_POINTER_ID
                isDragging = false
                if (currentScale <= MIN_SCALE + EPSILON) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                }
            }
        }

        return true
    }

    private fun updateBaseMatrix() {
        val drawable = drawable ?: return
        val drawableWidth = drawable.intrinsicWidth
        val drawableHeight = drawable.intrinsicHeight
        if (drawableWidth <= 0 || drawableHeight <= 0 || width <= 0 || height <= 0) {
            return
        }

        val drawableRect = RectF(0f, 0f, drawableWidth.toFloat(), drawableHeight.toFloat())
        val viewRect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        baseMatrix.setRectToRect(drawableRect, viewRect, Matrix.ScaleToFit.CENTER)
        applyMatrix()
    }

    private fun applyMatrix() {
        finalMatrix.set(baseMatrix)
        finalMatrix.postConcat(zoomMatrix)
        imageMatrix = finalMatrix
        updateDisplayRect()
    }

    private fun updateDisplayRect() {
        val drawable = drawable ?: return
        displayRect.set(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        finalMatrix.mapRect(displayRect)
    }

    private fun canMoveHorizontally(dx: Float): Boolean {
        if (displayRect.width() <= width + EPSILON) return false
        return if (dx > 0) {
            displayRect.left < -EPSILON
        } else {
            displayRect.right > width + EPSILON
        }
    }

    private fun constrainPan() {
        val drawable = drawable ?: return
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()

        val rect = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        finalMatrix.set(baseMatrix)
        finalMatrix.postConcat(zoomMatrix)
        finalMatrix.mapRect(rect)

        var deltaX = 0f
        var deltaY = 0f

        if (rect.width() <= viewWidth) {
            deltaX = viewWidth / 2f - rect.centerX()
        } else if (rect.left > 0) {
            deltaX = -rect.left
        } else if (rect.right < viewWidth) {
            deltaX = viewWidth - rect.right
        }

        if (rect.height() <= viewHeight) {
            deltaY = viewHeight / 2f - rect.centerY()
        } else if (rect.top > 0) {
            deltaY = -rect.top
        } else if (rect.bottom < viewHeight) {
            deltaY = viewHeight - rect.bottom
        }

        if (deltaX != 0f || deltaY != 0f) {
            zoomMatrix.postTranslate(deltaX, deltaY)
        }
    }

    private inner class ScaleListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val newScale = (currentScale * detector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
            val scaleFactor = newScale / currentScale
            zoomMatrix.postScale(scaleFactor, scaleFactor, detector.focusX, detector.focusY)
            currentScale = newScale
            constrainPan()
            applyMatrix()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            if (currentScale <= MIN_SCALE + EPSILON) {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
    }

    companion object {
        private const val MIN_SCALE = 1f
        private const val MAX_SCALE = 4f
        private const val INVALID_POINTER_ID = -1
        private const val EPSILON = 0.01f
    }
}

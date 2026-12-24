package com.nhaceq.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.widget.TextView;

/** Chữ một dòng: vừa chỗ thì đứng yên, dài quá thì chạy qua rồi chạy lại để đọc được hết, không cắt bằng dấu ba chấm. */
@SuppressLint("AppCompatCustomView") // nằm cả trong Activity thường của AutoCar
public final class SlideText extends TextView {
    static final long PAUSE_MS = 1_500;
    private static final float DP_PER_SECOND = 40;
    private static final long FRAME_MS = 33;

    private long startedAt = SystemClock.uptimeMillis();

    public SlideText(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int before, int after) {
        super.onTextChanged(text, start, before, after);
        startedAt = SystemClock.uptimeMillis();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        String text = getText().toString();
        int left = getCompoundPaddingLeft();
        int room = getWidth() - left - getCompoundPaddingRight();
        float hidden = getPaint().measureText(text) - room;
        if (hidden <= 1 || room <= 0) {
            super.onDraw(canvas);
            return;
        }
        getPaint().setColor(getCurrentTextColor());
        canvas.save();
        canvas.clipRect(left, 0, left + room, getHeight());
        float speed = DP_PER_SECOND * getResources().getDisplayMetrics().density / 1000;
        canvas.drawText(text, left - offset(SystemClock.uptimeMillis() - startedAt, hidden, speed), getBaseline(), getPaint());
        canvas.restore();
        postInvalidateDelayed(FRAME_MS);
    }

    /** Chữ đã trượt sang trái bao nhiêu: nghỉ ở đầu, chạy tới cuối, nghỉ, rồi chạy về. [speed]: điểm ảnh mỗi mili giây. */
    static float offset(long elapsed, float hidden, float speed) {
        long travel = (long) Math.ceil(hidden / speed);
        long t = elapsed % (2 * (PAUSE_MS + travel));
        if (t < PAUSE_MS) {
            return 0;
        }
        t -= PAUSE_MS;
        if (t < travel) {
            return t * speed;
        }
        t -= travel;
        return t < PAUSE_MS ? hidden : Math.max(0, hidden - (t - PAUSE_MS) * speed);
    }
}

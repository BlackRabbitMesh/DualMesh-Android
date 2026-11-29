package com.dualmesh.hub;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class HubUi {
    final Context context;
    final boolean dark;
    final int background, surface, raised, stroke, text, muted, accent, onAccent, tint, danger, pending;

    HubUi(Context context, boolean dark) {
        this.context = context;
        this.dark = dark;
        background = dark ? 0xff0d0f0e : 0xfffafbf9;
        surface = dark ? 0xff191b19 : Color.WHITE;
        raised = dark ? 0xff262926 : 0xffeaf0ef;
        stroke = dark ? 0xff333a34 : 0xffdbe5e3;
        text = dark ? 0xffedf5f4 : 0xff142a30;
        muted = dark ? 0xffacbfc2 : 0xff496368;
        accent = dark ? 0xff8ce99a : 0xff206a41;
        onAccent = dark ? 0xff0b302b : Color.WHITE;
        tint = dark ? 0xff213b27 : 0xffdceee0;
        danger = dark ? 0xffffaea6 : 0xff9c311f;
        pending = dark ? 0xffffd290 : 0xff815210;
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable shape(int color, int radius, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (border != Color.TRANSPARENT) shape.setStroke(dp(1), border);
        return shape;
    }

    void action(View view, int fill, int radius, int border, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x20ffffff : 0x15082c32),
                shape(fill, radius, border), shape(Color.WHITE, radius, Color.TRANSPARENT)));
        view.setFocusable(true);
        view.setOnClickListener(ignored -> action.run());
    }

    TextView label(CharSequence value, int size, int color) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        return label;
    }

    TextView strong(CharSequence value, int size) {
        TextView label = label(value, size, text);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    void single(TextView label) {
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
    }

    LinearLayout row() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    LinearLayout column() {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    TextView pill(String caption, boolean selected, Runnable action) {
        TextView label = selected ? strong(caption, 13) : label(caption, 13, text);
        label.setTextColor(selected ? accent : text);
        label.setGravity(Gravity.CENTER);
        label.setMinHeight(dp(44));
        label.setPadding(dp(12), dp(5), dp(12), dp(5));
        label.setSelected(selected);
        action(label, selected ? tint : surface, 24, selected ? Color.TRANSPARENT : stroke, action);
        return label;
    }

    LinearLayout searchBar(EditText input){
        LinearLayout bar=row();
        bar.setBackground(shape(raised,22,Color.TRANSPARENT));
        bar.setPadding(dp(8),0,dp(6),0);
        bar.addView(icon("search",muted,19),new LinearLayout.LayoutParams(dp(28),dp(42)));
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(5),dp(8),0,dp(8));
        input.setMinHeight(dp(44));
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        bar.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        TextView clear=label("×",22,muted);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("Clear search");
        action(clear,Color.TRANSPARENT,14,Color.TRANSPARENT,()->input.setText(""));
        clear.setVisibility(input.length()==0?View.GONE:View.VISIBLE);
        bar.addView(clear,new LinearLayout.LayoutParams(dp(44),dp(44)));
        input.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence text,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence text,int start,int before,int count){
                clear.setVisibility(text.length()==0?View.GONE:View.VISIBLE);
            }
            @Override public void afterTextChanged(android.text.Editable text){}
        });
        return bar;
    }

    void filterSheet(String title,View fields,String extra,Runnable extraAction,Runnable apply){
        android.app.Dialog sheet=new android.app.Dialog(context);
        sheet.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout root=column();
        root.setPadding(dp(16),dp(12),dp(16),dp(16));
        root.setBackground(shape(surface,20,stroke));
        root.addView(strong(title,20));
        ScrollView scroll=new ScrollView(context);
        scroll.addView(fields);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=row();
        actions.addView(pill("Cancel",false,sheet::dismiss),new LinearLayout.LayoutParams(0,-2,1));
        if(extraAction!=null)actions.addView(pill(extra,false,()->{sheet.dismiss();extraAction.run();}),
                new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(pill("Apply",true,()->{sheet.dismiss();apply.run();}),new LinearLayout.LayoutParams(0,-2,1));
        root.addView(actions);
        sheet.setContentView(root);
        sheet.show();
        android.view.Window window=sheet.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(-1,-2);
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    android.app.Dialog detailSheet(String title, View content) {
        android.app.Dialog sheet = new android.app.Dialog(context);
        sheet.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout root = column();
        root.setPadding(dp(14), dp(9), dp(14), dp(10));
        root.setBackground(shape(surface,24,Color.TRANSPARENT));
        View handle = new View(context);
        handle.setBackground(shape(muted,4,Color.TRANSPARENT));
        LinearLayout.LayoutParams handlePosition = new LinearLayout.LayoutParams(dp(30), dp(4));
        handlePosition.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(handle,handlePosition);
        LinearLayout header = row();
        header.addView(strong(title,18),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(iconButton("close","Close",Color.TRANSPARENT,text,sheet::dismiss),
                new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(header);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        sheet.setContentView(root);
        sheet.show();
        android.view.Window window = sheet.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setGravity(Gravity.BOTTOM);
        int available=context.getResources().getDisplayMetrics().heightPixels;
        window.setLayout(-1,Math.round(available*.78f));
        return sheet;
    }

    android.app.Dialog managementPage(String title,View body){
        android.app.Dialog page=new android.app.Dialog(context);
        page.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout root=column();
        root.setBackgroundColor(background);
        root.setPadding(dp(12),0,dp(12),dp(8));
        LinearLayout bar=row();
        bar.addView(iconButton("back","Back",Color.TRANSPARENT,text,page::dismiss),
                new LinearLayout.LayoutParams(dp(44),dp(48)));
        TextView heading=strong(title,18);
        heading.setMaxLines(2);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(bar);
        root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        page.setContentView(root);
        page.show();
        android.view.Window window=page.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setLayout(-1,-1);
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        return page;
    }

    View iconButton(String icon, String description, int fill, int ink, Runnable action) {
        Glyph view = new Glyph(icon, ink, 22);
        view.setContentDescription(description);
        view.setTooltipText(description);
        action(view, fill, 18, Color.TRANSPARENT, action);
        return view;
    }

    View icon(String type, int ink, int size) { return new Glyph(type, ink, size); }

    private final class Glyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String name;
        private final int size;

        Glyph(String name, int color, int size) {
            super(context);
            this.name = name;
            this.size = size;
            paint.setColor(color);
            paint.setStrokeWidth(1.75f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override public void setContentDescription(CharSequence contentDescription) {
            super.setContentDescription(contentDescription);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float dimension = dp(size);
            c.save();
            c.translate((getWidth() - dimension) / 2, (getHeight() - dimension) / 2);
            c.scale(dimension / 24, dimension / 24);
            switch (name) {
                case "messages": path(c, 4,5,20,5,20,16,10,16,5,20,5,16,4,16,4,5); break;
                case "person": c.drawCircle(12,7,3,paint); c.drawRoundRect(5,13,19,20,4,4,paint); break;
                case "map": path(c, 3,6,9,3,15,6,21,3,21,18,15,21,9,18,3,21,3,6); path(c,9,3,9,18); path(c,15,6,15,21); break;
                case "bot": c.drawRoundRect(4,7,20,19,4,4,paint); path(c,12,7,12,3); path(c,8,12,8,13); path(c,16,12,16,13); break;
                case "settings": path(c,3,6,21,6); path(c,3,12,21,12); path(c,3,18,21,18); path(c,8,3,8,9); path(c,16,9,16,15); path(c,10,15,10,21); break;
                case "channel": path(c,10,3,7,21); path(c,17,3,14,21); path(c,4,9,20,9); path(c,3,15,19,15); break;
                case "close": path(c,6,6,18,18); path(c,18,6,6,18); break;
                case "clear": path(c,5,6,19,6); path(c,9,6,9,3,15,3,15,6); path(c,7,6,8,20,16,20,17,6); break;
                case "switch": path(c,4,8,20,8,16,4); path(c,20,16,4,16,8,20); break;
                case "share": path(c,6,12,17,5); path(c,6,12,17,19); c.drawCircle(5,12,2,paint); c.drawCircle(18,4,2,paint); c.drawCircle(18,20,2,paint); break;
                case "play": path(c,8,5,19,12,8,19,8,5); break;
                case "pause": path(c,9,5,9,19); path(c,15,5,15,19); break;
                case "overflow": path(c,12,5,12,5.2f); path(c,12,12,12,12.2f); path(c,12,19,12,19.2f); break;
                case "back": path(c,14,5,7,12,14,19); path(c,7,12,21,12); break;
                case "search": c.drawCircle(10,10,5.5f,paint); path(c,14.5f,14.5f,20,20); break;
                case "send": path(c,3,4,21,12,3,20,6,12,3,4); path(c,6,12,13,12); break;
                case "plus": path(c,12,4,12,20); path(c,4,12,20,12); break;
                case "arrow": path(c,9,6,15,12,9,18); break;
                case "pin": c.drawCircle(12,12,6,paint); path(c,12,2,12,5); path(c,12,19,12,22); path(c,2,12,5,12); path(c,19,12,22,12); break;
                case "refresh": c.drawArc(4,4,20,20,30,300,false,paint); path(c,20,4,20,10,14,10); break;
                case "clock": c.drawCircle(12,12,8,paint); path(c,12,7,12,12,15,14); break;
                case "check": path(c,5,12,10,17,19,7); break;
                case "double": path(c,2,12,7,17,16,7); path(c,12,16,21,6); break;
                case "warning": c.drawCircle(12,12,8,paint); path(c,12,7,12,12); path(c,12,16,12,16.2f); break;
                case "star": path(c,12,3,15,9,21,10,17,15,18,21,12,18,6,21,7,15,3,10,9,9,12,3); break;
                case "tower": path(c,6,21,12,8,18,21); path(c,8,17,16,17); c.drawArc(5,1,19,15,208,125,false,paint); break;
                case "room": path(c,4,8,12,3,20,8,20,20,4,20,4,8); path(c,9,20,9,14,15,14,15,20); break;
                case "sensor": path(c,3,12,7,12,10,5,14,19,17,12,21,12); break;
                case "brand": path(c,4,17,11,7,20,16,4,17); c.drawCircle(4,17,1.6f,paint); c.drawCircle(11,7,1.6f,paint); c.drawCircle(20,16,1.6f,paint); break;
                default: c.drawCircle(12,12,6,paint);
            }
            c.restore();
        }

        private void path(Canvas canvas, float... points) {
            Path path = new Path();
            path.moveTo(points[0],points[1]);
            for (int i=2; i<points.length; i+=2) path.lineTo(points[i],points[i+1]);
            canvas.drawPath(path, paint);
        }
    }
}

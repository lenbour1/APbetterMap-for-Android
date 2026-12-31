package app.apbettermap.mobile;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.ArrayList;
import java.util.List;

final class MapCanvas extends View {
    interface OnPoint { void select(Atlas.Point point); }
    interface OnSpecial { void select(KiboTracker.Mark mark); }
    private final Atlas atlas;
    private final boolean mini;
    private final KiboPins badges;
    private final RouteDrawing route;
    private final TrailRaster raster = new TrailRaster();
    private final float density;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final List<Atlas.Point> pins = new ArrayList<>();
    private final Runnable redraw = this::postInvalidateOnAnimation;
    private final Runnable tracking = this::refreshTracking;
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;
    private int[] grid = new int[0];
    private int requested = -1;
    private int loadSerial;
    private boolean loading;
    private int retryDelay = 1000;
    private final Runnable retryLoad = () -> {
        if (isShown() && requested >= 0 && this.data == null && !loading) load(requested);
    };
    private float zoom, cx = 4096, cy = 4096;
    private TerrainMatcher.Fix fix;
    private Atlas.Point focus;
    private boolean follow = true, trailOnly, previewRoute;
    private String message = "地图载入中";
    Atlas.Region data;
    Runnable onLoaded;
    OnPoint onPoint;
    OnSpecial onSpecial;

    MapCanvas(Context context) {
        this(context,false);
    }

    MapCanvas(Context context, boolean mini) {
        super(context);
        this.mini = mini;
        density = getResources().getDisplayMetrics().density;
        atlas = Atlas.get(context);
        badges = new KiboPins(atlas,density,mini);
        route = new RouteDrawing(atlas, mini, density);
        setClickable(!mini);
        setContentDescription(mini ? "跟随地图" : "双指缩放地图，点按标记查看详情");
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                scale(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent start, MotionEvent current, float dx, float dy) {
                if (pinch.isInProgress() || zoom == 0) return false;
                follow = false;
                cx += dx / zoom;
                cy += dy / zoom;
                constrain();
                invalidate();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                MapCanvas.super.performClick();
                return selectAt(e.getX(),e.getY());
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                scale(1.7f, e.getX(), e.getY());
                return true;
            }
        });
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        atlas.trails.watch(redraw);
        atlas.tracking.watch(tracking);
        if (atlas.tracking.active) tracking.run();
        if (requested >= 0 && data == null && !loading) post(retryLoad);
    }
    private void refreshTracking() { update(atlas.tracking.fix); }
    @Override protected void onDetachedFromWindow() {
        removeCallbacks(retryLoad);
        raster.clear();
        atlas.trails.unwatch(redraw);
        atlas.tracking.unwatch(tracking);
        super.onDetachedFromWindow();
    }
    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && requested >= 0 && data == null && !loading && isAttachedToWindow()) {
            removeCallbacks(retryLoad);
            postDelayed(retryLoad,retryDelay);
        }
    }
    private boolean selectAt(float x, float y) {
        if (onPoint == null) return true;
        if (onSpecial != null && data != null && zoom > 0) {
            var mark = badges.at(boundX(x),boundY(y),zoom,data.index,atlas.hideDone);
            if (mark != null) {
                onSpecial.select(mark);
                return true;
            }
        }
        float nearest = 22 * density;
        Atlas.Point choice = null;
        for (Atlas.Point point : pins) {
            float distance = (float) Math.hypot(sx(point.x)-x, sy(point.y)-y);
            if (distance < nearest) {
                choice = point;
                nearest = distance;
            }
        }
        focus = choice;
        onPoint.select(choice);
        invalidate();
        return true;
    }
    @Override public boolean performClick() {
        super.performClick();
        return selectAt(getWidth()/2f,getHeight()/2f);
    }
    // Only onSingleTapConfirmed can distinguish a pin tap from a pan or double tap.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (mini) return false;
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }

    void browse(int region) {
        previewRoute = false;
        follow = false;
        load(region);
    }
    void load(int region) {
        if (region == requested && (data != null || loading)) return;
        removeCallbacks(retryLoad);
        if (region != requested) retryDelay = 1000;
        loading = true;
        int serial = ++loadSerial;
        requested = region;
        message = "地图载入中";
        data = null;
        pins.clear();
        focus = null;
        invalidate();
        atlas.load(region, d -> {
            if (loadSerial != serial) return;
            loading = false;
            data = d;
            if (d == null) {
                message = "地图读取失败，正在重试";
                postDelayed(retryLoad,retryDelay);
                retryDelay = Math.min(30000,retryDelay*2);
            } else {
                retryDelay = 1000;
                reset();
                if (follow && fix != null && fix.region == region) follow();
                if (previewRoute) fitRoute();
                if (onLoaded != null) onLoaded.run();
            }
            invalidate();
        });
    }
    private float minimum() {
        if (data == null) return .01f;
        return Math.max(.01f, Math.min(getWidth(), getHeight()) / (float) (data.end-data.start));
    }
    void reset() {
        cx = cy = 4096;
        zoom = Math.max(minimum(), mini ? .27f * density : .22f * density);
        focus = null;
        invalidate();
    }
    private void constrain() {
        if (data == null) return;
        cx = Math.max(data.start, Math.min(data.end, cx));
        cy = Math.max(data.start, Math.min(data.end, cy));
    }
    void zoomBy(float factor) { scale(factor, getWidth()/2f, getHeight()/2f); }
    private void scale(float factor, float x, float y) {
        if (data == null || zoom <= 0) return;
        float prev = zoom;
        zoom = Math.max(minimum(), Math.min(1.8f * density, zoom * factor));
        if (!mini) {
            cx += (x - getWidth()/2f) * (1/prev - 1/zoom);
            cy += (y - getHeight()/2f) * (1/prev - 1/zoom);
            constrain();
        }
        invalidate();
    }
    void show(Atlas.Point point) {
        follow = false;
        focus = point;
        cx = point.x;
        cy = point.y;
        zoom = Math.max(.72f * density, zoom);
        invalidate();
    }
    void show(KiboTracker.Mark mark) {
        follow = false;
        focus = null;
        cx = mark.x;
        cy = mark.y;
        zoom = Math.max(.60f*density,minimum());
        invalidate();
    }
    void showTrail(Rect bounds) {
        trailOnly = true;
        fit(bounds);
    }
    void showRoute() {
        RouteFiles.Line line = atlas.guide.line();
        if (line == null) return;
        trailOnly = false;
        follow = false;
        if (data == null || data.index != line.region) {
            previewRoute = true;
            load(line.region);
        } else fitRoute();
    }
    private void fitRoute() {
        previewRoute = false;
        RouteFiles.Line line = atlas.guide.line();
        if (line == null || data == null || data.index != line.region) return;
        Rect bounds = new Rect();
        for (PointF p : line.points) {
            int x = Math.round(p.x), y = Math.round(p.y);
            bounds.union(x, y, x + 1, y + 1);
        }
        fit(bounds);
    }
    private void fit(Rect bounds) {
        follow = false;
        focus = null;
        pins.clear();
        cx = bounds.exactCenterX();
        cy = bounds.exactCenterY();
        WindowInsets insets = getRootWindowInsets();
        float above = 81*density + (insets==null ? 0 : insets.getSystemWindowInsetTop());
        float below = 94*density + (insets==null ? 0 : insets.getSystemWindowInsetBottom());
        float width = Math.max(getWidth()*.48f,getWidth()-118*density);
        float height = Math.max(getHeight()*.35f,getHeight()-above-below);
        float fit = Math.min(width/bounds.width(),height/bounds.height());
        zoom = Math.max(minimum(),Math.min(.85f*density,fit));
        // Keep the route clear of the controls even near the atlas boundary.
        cx = fitAxis(cx,bounds.left,bounds.right,getWidth(),44*density);
        cy = fitAxis(cy,bounds.top,bounds.bottom,getHeight(),(above+below)/2) + (below-above)/(2*zoom);
        invalidate();
    }
    private float fitAxis(float center,int low,int high,float size,float padding) {
        float half = size / (2*zoom);
        float room = Math.max(0,half - padding/zoom);
        float edge = Math.min(half,(data.end-data.start)/2f);
        float desired = Math.max(data.start+edge,Math.min(data.end-edge,center));
        if (high-low > 2*room) return center;
        return Math.max(high-room,Math.min(low+room,desired));
    }
    void endTrail() { trailOnly = false; invalidate(); }
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        if (trailOnly && data != null && width > 0 && height > 0) {
            TrailStore.Layer layer = atlas.trails.layer(data.index);
            if (layer != null && !layer.bounds.isEmpty()) showTrail(layer.bounds);
        }
    }
    void clearSelection() { focus = null; invalidate(); }
    void update(TerrainMatcher.Fix position) {
        fix = position;
        if (position != null && follow) follow();
        invalidate();
    }
    void follow() {
        follow = true;
        if (fix == null) { reset(); return; }
        if (requested != fix.region) load(fix.region);
        cx = fix.x;
        cy = fix.y;
        focus = null;
        invalidate();
    }
    private float sx(int x) { return (x - cx) * zoom + getWidth() / 2f; }
    private float sy(int y) { return (y - cy) * zoom + getHeight() / 2f; }
    private int boundX(float px) { return (int) (cx + (px-getWidth()/2f) / zoom); }
    private int boundY(float py) { return (int) (cy + (py-getHeight()/2f) / zoom); }
    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xff214b4c);
        int width = getWidth(), height = getHeight();
        if (data == null) {
            brush.setColor(Color.WHITE);
            brush.setTextSize(15 * density);
            brush.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(message, width/2f, height/2f, brush);
            return;
        }
        int start = data.start, end = data.end;
        brush.setAlpha(255);
        rect.set(sx(start), sy(start), sx(end), sy(end));
        canvas.drawBitmap(data.preview, null, rect, brush);
        int x0 = Math.max(start, boundX(0))/1024, x1 = Math.min(end-1, boundX(width))/1024;
        int y0 = Math.max(start, boundY(0))/1024, y1 = Math.min(end-1, boundY(height))/1024;
        if (data.index != 2 && zoom > .17f && (x1-x0+1)*(y1-y0+1) <= Atlas.TILES_PER_VIEW) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) {
                Bitmap tile = atlas.tile(data.index, x, y, redraw);
                if (tile == null) continue;
                rect.set(sx(x*1024), sy(y*1024), sx((x+1)*1024), sy((y+1)*1024));
                canvas.drawBitmap(tile, null, rect, brush);
            }
        }
        TrailStore trails = atlas.trails;
        TrailStore.Layer layer = trails.layer(data.index);
        if (layer != null) layer.draw(canvas,sx(0),sy(0),zoom,density,trails.style,raster);
        if (!trailOnly) {
            route.path(canvas, data.index, sx(0), sy(0), zoom);
            drawPoints(canvas,width,height);
            WindowInsets insets = getRootWindowInsets();
            route.target(canvas, data.index, sx(0), sy(0), zoom, fix,
                    insets == null ? 0 : insets.getSystemWindowInsetTop());
        }
        if (fix != null && fix.region == data.index) {
            PlayerMotion motion = atlas.motion;
            trails.style.drawPlayer(canvas, sx(fix.x), sy(fix.y), density, motion.heading,
                    motion.aheadX * zoom, motion.aheadY * zoom);
        }
        badges.draw(canvas,data.index,sx(0),sy(0),zoom,atlas.hideDone);
    }
    private void drawPoints(Canvas canvas, int width, int height) {
        int margin = (int) (24 * density);
        int left = Math.max(0, boundX(-margin)/256), right = Math.min(31, boundX(width+margin)/256);
        int top = Math.max(0, boundY(-margin)/256), bottom = Math.min(31, boundY(height+margin)/256);
        float size = (mini ? 15 : 23) * density;
        int columns = (int) (width / size) + 4, rows = (int) (height / size) + 4;
        if (grid.length != rows*columns) grid = new int[rows*columns];
        else java.util.Arrays.fill(grid, 0);
        pins.clear();
        for (int row = top; row <= bottom; row++) for (int col = left; col <= right; col++) {
            List<Atlas.Point> list = data.cells.get(row*32 + col);
            if (list == null) continue;
            for (Atlas.Point p : list) {
                if (p == focus || !p.matchesType || !Boolean.TRUE.equals(data.visible.get(p.layer.name))) continue;
                float px = sx(p.x), py = sy(p.y);
                if (px < -size/2 || py < -size/2 || px > width+size/2 || py > height+size/2) continue;
                if (atlas.hideDone && p.done()) continue;
                int gridId = 1 + Math.round(px/size) + (1 + Math.round(py/size))*columns;
                if (overlaps(p,gridId,columns,size)) continue;
                pins.add(p);
                grid[gridId] = pins.size();
                drawPin(canvas, p, size);
            }
        }
        if (!mini) {
            brush.setTextAlign(Paint.Align.CENTER);
            brush.setTypeface(Typeface.DEFAULT_BOLD);
            brush.setTextSize(15 * density);
            for (Atlas.Label label : data.labels) {
                float x = sx(label.x), y = sy(label.y);
                brush.setColor(0xf40c302c);
                brush.setStrokeWidth(3.2f * density);
                brush.setStyle(Paint.Style.STROKE);
                canvas.drawText(label.name, x, y, brush);
                brush.setStyle(Paint.Style.FILL);
                brush.setColor(0xfffff8e5);
                canvas.drawText(label.name, x, y, brush);
            }
        }
        if (focus != null) {
            pins.add(focus);
            brush.setColor(0xfffcd675);
            canvas.drawCircle(sx(focus.x), sy(focus.y), size*.85f, brush);
            drawPin(canvas, focus, size*1.35f);
        }
    }
    private boolean overlaps(Atlas.Point point, int cell, int columns, float size) {
        if (grid[cell] != 0) return true;
        for (int row = cell-columns; row <= cell+columns; row += columns) {
            for (int i = row-1; i <= row+1; i++) {
                if (grid[i] == 0) continue;
                Atlas.Point other = pins.get(grid[i]-1);
                float dx = (point.x-other.x)*zoom, dy = (point.y-other.y)*zoom;
                if (dx*dx + dy*dy < size*size) return true;
            }
        }
        return false;
    }
    private void drawSprite(Canvas canvas, Bitmap icon, float x, float y, float radius) {
        float scale = radius / Math.max(icon.getWidth(), icon.getHeight());
        float halfWidth = icon.getWidth() * scale, halfHeight = icon.getHeight() * scale;
        rect.set(x-halfWidth, y-halfHeight, x+halfWidth, y+halfHeight);
        canvas.drawBitmap(icon, null, rect, brush);
    }
    private void drawHabitat(Canvas canvas, Atlas.Point point, float x, float y, float radius) {
        // A single tap target for the entire habitat, with only the selected species visible.
        Bitmap[] icons = point.portraits;
        if (point.portraitCount == 2) {
            drawSprite(canvas, icons[0], x + radius*.39f, y - radius*.30f, radius*.68f);
            drawSprite(canvas, icons[1], x - radius*.39f, y + radius*.30f, radius*.68f);
            return;
        }
        float step = radius*.49f;
        float small = radius*.56f;
        if (point.portraitCount == 3) {
            drawSprite(canvas, icons[0], x, y-step, small);
        } else {
            drawSprite(canvas, icons[0], x-step, y-step, small);
            drawSprite(canvas, icons[3], x+step, y-step, small);
        }
        drawSprite(canvas, icons[1], x-step, y+step, small);
        drawSprite(canvas, icons[2], x+step, y+step, small);
    }
    private void drawPin(Canvas canvas, Atlas.Point p, float size) {
        float x = sx(p.x), y = sy(p.y), r = size*.5f;
        boolean done = p.done();
        if (p.portraitCount > 1 || p.icon != null) {
            brush.setAlpha(done ? 115 : 255);
            if (p.portraitCount > 1) drawHabitat(canvas, p, x, y, r);
            else drawSprite(canvas, p.icon, x, y, r);
            brush.setAlpha(255);
        } else {
            brush.setColor(p.layer.color);
            if (done) brush.setAlpha(115);
            canvas.drawCircle(x,y,r*.75f,brush);
        }
        if (done) {
            x += r*.65f;
            y += r*.65f;
            brush.setColor(0xff123c39);
            canvas.drawCircle(x,y,r*.78f,brush);
            brush.setColor(0xff72fab2);
            brush.setStrokeWidth(2*density);
            canvas.drawLine(x-r*.5f,y,x-r*.12f,y+r*.45f,brush);
            canvas.drawLine(x-r*.12f,y+r*.45f,x+r*.6f,y-r*.45f,brush);
        }
    }
}

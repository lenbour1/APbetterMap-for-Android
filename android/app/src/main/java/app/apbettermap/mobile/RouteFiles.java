package app.apbettermap.mobile;

import android.graphics.PointF;
import android.util.JsonReader;
import android.util.JsonToken;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static app.apbettermap.mobile.ImportFiles.MIB;

/** Translates map coordinates only. No workshop actions, images or programs are loaded. */
final class RouteFiles {
    static final int MAX_LINES = 300, MAX_POINTS = 100000;
    private static final Pattern SEGMENT = Pattern.compile("(?:subroutes/([A-Za-z0-9][A-Za-z0-9_-]{0,63})/)?([0-9]{4})\\.jsonl");

    static final class Line {
        final String name;
        final int region;
        final List<PointF> points;
        Line(String name, int region, List<PointF> points) {
            this.name = name;
            this.region = region;
            this.points = points;
        }
        float metres(int start, int end) {
            PointF a = points.get(start), b = points.get(end);
            return (float)Math.hypot(b.x - a.x, b.y - a.y) * KiboTracker.metresPerPixel(region);
        }
        int length() {
            float distance = 0;
            for (int i = 1; i < points.size(); i++) distance += metres(i - 1, i);
            return Math.round(distance);
        }
    }

    static final class Pack {
        final String name, credit;
        final List<Line> lines;
        Pack(String name, String credit, List<Line> lines) {
            this.name = name;
            this.credit = credit;
            this.lines = lines;
        }
    }

    private static String title(String value, String fallback) {
        String cleaned = value.replaceAll("[\\p{Cc}\\p{Cf}]", " ").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.substring(0, Math.min(cleaned.length(), 100));
    }

    private static int region(int area) throws IOException {
        return switch (area) {
            case 100000 -> 0;
            case 101000 -> 1;
            case 200000 -> 2;
            default -> throw new IOException("此路线包含尚未支持的地图");
        };
    }
    private static PointF checked(int region, double x, double y) throws IOException {
        int start = region == 2 ? 3072 : 0;
        if (!Double.isFinite(x) || !Double.isFinite(y) || x < start || y < start
                || x > Atlas.WORLD - start || y > Atlas.WORLD - start) {
            throw new IOException("路线坐标越出当前地图");
        }
        return new PointF((float)x, (float)y);
    }

    // The village's 2048-square map is centered and rotated by 180° in APbetterMap.
    static PointF project(int region, double x, double z) throws IOException {
        return switch (region) {
            case 0 -> checked(0, 4096 + (x - 11) * 8192 / 2100, 4096 - (z + 44) * 8192 / 2100);
            case 1 -> checked(1, 4096 + (x - 600) * 8192 / 2500, 4096 - (z - 600) * 8192 / 2500);
            case 2 -> checked(2, 4096 - (x - 20) * 2048 / 350, 4096 + (z + 2.2894) * 2048 / 350);
            default -> throw new IOException("未知地图");
        };
    }

    private static void add(List<PointF> points, PointF point) {
        if (points.isEmpty() || !point.equals(points.get(points.size() - 1))) points.add(point);
    }
    private static void checkCount(int current, int limit) throws IOException {
        if (current < 1 || current > limit) throw new IOException("路线为空或点位数量超限");
    }
    private static Pack ap(JSONObject root) throws IOException, JSONException {
        int version = root.getInt("version");
        int area = Arrays.asList(TerrainMatcher.REGIONS).indexOf(root.getString("region"));
        if (area < 0 || (version != 1 && version != 2) || !"route".equals(root.getString("kind"))) {
            throw new IOException("不支持该 APbetterMap 文件版本或地图");
        }
        JSONArray strokes = root.getJSONArray("strokes");
        checkCount(strokes.length(), MAX_LINES);
        List<Line> lines = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < strokes.length(); i++) {
            JSONObject stroke = strokes.getJSONObject(i);
            String label = title(stroke.optString("label"), String.valueOf(i + 1));
            JSONArray pairs = stroke.getJSONArray("points");
            checkCount(pairs.length(), 3000);
            total += pairs.length();
            checkCount(total, MAX_POINTS);
            List<PointF> points = new ArrayList<>();
            for (int j = 0; j < pairs.length(); j++) {
                JSONArray pair = pairs.getJSONArray(j);
                if (pair.length() != 2) throw new IOException("路线点需包含一对坐标");
                add(points, checked(area, pair.getDouble(0), pair.getDouble(1)));
            }
            lines.add(new Line("路线 " + label, area, points));
        }
        return new Pack(title(root.optString("name"), Atlas.NAMES[area] + " · 自定义路线"),
                title(root.optString("author"), "APbetterMap"), lines);
    }
    private static JSONArray departures(JSONObject root) throws JSONException, IOException {
        JSONArray parts = root.has("subroutes") ? root.getJSONArray("subroutes") : new JSONArray().put(root);
        checkCount(parts.length(), MAX_LINES);
        return parts;
    }
    private static Pack patrol(JSONObject root) throws IOException, JSONException {
        if (root.getInt("version") != 1) throw new IOException("目前支持 OK-AP 巡游 v1");
        JSONArray parts = departures(root);
        List<Line> lines = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            int area = region(part.getInt("area"));
            JSONArray targets = part.getJSONArray("points");
            checkCount(targets.length(), MAX_POINTS);
            total += targets.length();
            checkCount(total, MAX_POINTS);
            List<PointF> points = new ArrayList<>();
            for (int j = 0; j < targets.length(); j++) {
                JSONObject p = targets.getJSONObject(j);
                add(points, project(area, p.getDouble("x"), p.getDouble("z")));
            }
            lines.add(new Line(title(part.optString("name"), "巡游 " + (i + 1)), area, points));
        }
        return new Pack(title(root.optString("name"), "巡游"), "OK-AP 巡游", lines);
    }

    /** A ZIP may put its manifest last. Retain only coordinates until the area is known. */
    private static final class Workshop {
        private final Map<String, SortedMap<Integer, List<PointF>>> segments = new HashMap<>();
        private String manifest, file;
        private int samples;

        void entry(String name, InputStream data) throws IOException {
            if (name.equals("route.json") || name.equals("patrol.json")) {
                if (manifest != null) throw new IOException("请选择单个路线包");
                file = name;
                manifest = ImportFiles.json(data, 2 * MIB);
                return;
            }
            Matcher match = SEGMENT.matcher(name);
            if (!match.matches()) return;
            String key = match.group(1) == null ? "" : match.group(1);
            int ordinal = Integer.parseInt(match.group(2));
            List<PointF> path = new ArrayList<>();
            // JSONL has several top-level values. JsonReader skips even large image fields in a stream.
            JsonReader reader = new JsonReader(new InputStreamReader(data, StandardCharsets.UTF_8));
            reader.setLenient(true);
            reader.beginObject();
            boolean start = false, end = false;
            while (reader.hasNext()) {
                String field = reader.nextName();
                if (field.equals("start")) start = true;
                if (field.equals("end")) end = true;
                reader.skipValue();
            }
            reader.endObject();
            if (!start || !end) throw new IOException("路线段缺少起点或终点");
            while (reader.peek() != JsonToken.END_DOCUMENT) {
                reader.beginArray();
                reader.beginArray();
                float x = (float)reader.nextDouble();
                float z = (float)reader.nextDouble();
                reader.endArray();
                while (reader.hasNext()) reader.skipValue();
                reader.endArray();
                checkCount(++samples, MAX_POINTS);
                add(path, new PointF(x, z));
            }
            checkCount(path.size(), MAX_POINTS);
            segments.computeIfAbsent(key, unused -> new TreeMap<>()).put(ordinal, path);
        }
        Pack complete() throws IOException, JSONException {
            if (manifest == null) throw new IOException("请直接选择工坊下载的 ZIP 文件");
            JSONObject root = new JSONObject(manifest);
            if (file.equals("patrol.json")) return patrol(root);
            if (root.getInt("version") != 3) throw new IOException("目前支持 OK-AP 路线 v3");
            JSONArray parts = departures(root);
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.getJSONObject(i);
                int area = region(part.getInt("area"));
                String id = root.has("subroutes") ? part.getString("id") : "";
                SortedMap<Integer, List<PointF>> chunks = segments.remove(id);
                if (chunks == null) throw new IOException("路线包缺少对应的 JSONL 路径");
                String name = title(part.optString("name"), "路线 " + (i + 1));
                int ordinal = 1;
                List<PointF> points = new ArrayList<>();
                for (Map.Entry<Integer, List<PointF>> chunk : chunks.entrySet()) {
                    if (chunk.getKey() != ordinal++) throw new IOException("路线段编号不连续");
                    List<PointF> samples = chunk.getValue();
                    PointF from = samples.get(0);
                    PointF first = project(area, from.x, from.y);
                    if (!points.isEmpty()) {
                        PointF last = points.get(points.size() - 1);
                        double gap = Math.hypot(first.x - last.x, first.y - last.y) * KiboTracker.metresPerPixel(area);
                        if (gap > 25) {
                            lines.add(new Line(name, area, points));
                            points = new ArrayList<>();
                        }
                    }
                    for (PointF raw : samples) add(points, project(area, raw.x, raw.y));
                }
                lines.add(new Line(name, area, points));
            }
            checkCount(lines.size(), MAX_LINES);
            if (!segments.isEmpty()) throw new IOException("路线段与清单不匹配");
            return new Pack(title(root.optString("name"), "社区路线"), "OK-AP 路线", lines);
        }
    }

    static Pack read(InputStream source) throws IOException {
        BufferedInputStream input = new BufferedInputStream(source, 32768);
        try {
            input.mark(2);
            boolean zip = input.read() == 'P' && input.read() == 'K';
            input.reset();
            if (zip) {
                Workshop work = new Workshop();
                ImportFiles.archive(input, 1000, 96 * MIB, work::entry);
                return work.complete();
            }
            JSONObject doc = new JSONObject(ImportFiles.json(input, 2 * MIB));
            if ("APbetterMap".equals(doc.optString("app"))) return ap(doc);
            if (doc.has("points") || doc.has("subroutes") && doc.optInt("version") == 1) return patrol(doc);
            throw new IOException("OK-AP 路线需导入包含 JSONL 的完整 ZIP");
        } catch (JSONException | IllegalStateException | IllegalArgumentException malformed) {
            throw new IOException("路线格式有误，请选择 APbetterMap 路线或 OK-AP 工坊文件", malformed);
        }
    }
}

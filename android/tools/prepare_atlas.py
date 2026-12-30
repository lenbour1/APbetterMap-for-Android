"""Prepare a private Android atlas from the user's APbetterMap installation."""
import argparse
from collections import Counter
import json
from pathlib import Path
import shutil
import sys
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile

import cv2
import numpy as np

from atlas_icons import classify, legend, load_catalog

ROOT = Path(__file__).resolve().parents[1]


def descriptor_pairs():
    # Fixed BRIEF-like comparisons inside the minimap ring, avoiding the cursor.
    rng = np.random.default_rng(297)
    offsets = []
    while len(offsets) < 256:
        x, y = rng.integers(-46, 47, 2)
        if 19**2 <= x*x + y*y <= 45**2 and (x >= -39 or abs(y) < 14):
            offsets.append((x, y))
    return np.asarray(offsets, dtype=np.int8)


def write_index(folder, frame, pairs, village):
    gray = cv2.cvtColor(cv2.resize(frame, (2048, 2048), interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2GRAY)
    start, end = (768, 1280) if village else (0, 2048)
    gray = gray[start:end, start:end].copy()
    gray.tofile(folder / 'terrain.atlas')
    smooth = cv2.GaussianBlur(gray, (0, 0), 2.3)
    # Each index cell is 16 world pixels. Skip incomplete windows at the edges.
    side = len(gray)
    key = np.zeros((side//4, side//4, 16), np.uint8)

    def grid(offset):
        x, y = map(int, offset)
        return smooth[48+y:side-48+y:4, 48+x:side-48+x:4]

    for bit, (p, q) in enumerate(pairs.reshape(-1, 2, 2)):
        key[12:-12, 12:-12, bit//8] |= (grid(p) > grid(q)).astype(np.uint8) << (bit % 8)
    key.tofile(folder / 'coarse.idx')


def webp(dest, pixels, quality):
    ok, buf = cv2.imencode('.webp', pixels, [cv2.IMWRITE_WEBP_QUALITY, quality])
    if not ok:
        raise RuntimeError(f'Cannot encode {dest}')
    buf.tofile(dest)


def build_region(folder, maps, name, pairs, geometry, poi, layers, spot_names):
    dest = folder / name
    dest.mkdir(parents=True, exist_ok=True)
    path = maps / 'cache' / f'{name}_z7_d2.png'
    frame = cv2.imdecode(np.fromfile(path, dtype=np.uint8), cv2.IMREAD_COLOR)
    if frame is None or frame.shape != (4096, 4096, 3):
        raise ValueError(f'Invalid map cache {path}')
    village = name == 'xll'
    write_index(dest, frame, pairs, village)
    start, end = (1536, 2560) if village else (0, 4096)
    area = frame[start:end, start:end]
    webp(dest / 'overview.webp', cv2.resize(area, (1024, 1024), interpolation=cv2.INTER_AREA), 88)
    for y in range(start, end, 512):
        for x in range(start, end, 512):
            webp(dest / f'{x//512}_{y//512}.webp', frame[y:y+512, x:x+512], 91)
    points = poi.POIIndex.load(name).points
    rows = []
    for p in points:
        if not (0 <= p.x < 8192 and 0 <= p.y < 8192):
            continue
        layer, category, display = classify(p, spot_names)
        if layer not in layers:
            layers[layer] = (category, Counter())
        family, counts = layers[layer]
        if family != category:
            raise ValueError('重名图层 ' + layer)
        counts[display] += 1
        row = [p.id, p.name, layer, round(p.x), round(p.y)]
        if display != p.name:
            row.append(display)
        rows.append(row)
    (dest / 'points.json').write_text(json.dumps(rows, separators=(',', ':'), ensure_ascii=False), encoding='utf-8')
    labels = []
    if name in geometry:
        labels = [[a.name, round(float(a.anchor[0])), round(float(a.anchor[1]))] for a in geometry[name].regions]
    (dest / 'labels.json').write_text(json.dumps(labels, ensure_ascii=False), encoding='utf-8')
    print(name, 'points', len(rows), 'labels', len(labels), 'MiB',
          round(sum(p.stat().st_size for p in dest.iterdir()) / 2**20, 2), flush=True)


def prepare(folder, install, project, extra_cache):
    # Use the same reader and map offsets as the matching desktop checkout.
    sys.path.insert(0, str(project))
    from bsm import poi, regions
    from bsm.mapdata import REGIONS

    maps = install / 'maps'
    poi.ROOT = install
    pairs = descriptor_pairs()
    pairs.tofile(folder / 'pairs.idx')
    geometry = regions.load_regions(maps / 'poi' / regions.FILENAME)
    spot_names, catalog = load_catalog() if extra_cache else ({}, {})
    layers = {}
    for name in REGIONS:
        build_region(folder, maps, name, pairs, geometry, poi, layers, spot_names)
    metadata = legend(folder, maps / 'poi' / 'icons', poi, layers, extra_cache, catalog)
    print('图层', len(metadata), flush=True)
    if not (folder / 'mapnode_playable_01.png').is_file():
        raise FileNotFoundError('缺少挑战图标，请先更新电脑端地图素材。')
    (folder / 'legend.json').write_text(json.dumps(metadata, ensure_ascii=False), encoding='utf-8')
    notice = install / '素材来源与免责声明.txt'
    if notice.is_file():
        shutil.copyfile(notice, folder / 'sources.txt')
    shutil.copyfile(project / 'assets/special_kibo_minimap.png', folder / 'special_kibo.png')
    routes = folder / 'routes'
    routes.mkdir()
    for route in sorted((project / 'assets/routes').glob('gzhzr-*.apbroute.json')):
        shutil.copyfile(route, routes / route.name)
    print('预设路线', len(list(routes.iterdir())), flush=True)


def main():
    parser = argparse.ArgumentParser(description='用本机 APbetterMap 素材生成星原随行个人地图包')
    parser.add_argument('--install', type=Path, required=True, help='运行过的 APbetterMap 电脑版目录')
    parser.add_argument('--project', type=Path, default=ROOT.parent, help='包含 bsm 和 assets 的源码目录')
    parser.add_argument('--output', type=Path, default=ROOT / 'out' / 'APbetterMap-personal.zip')
    parser.add_argument('--extra-icons', action='store_true', help='用素素地图补充图标、对决对手和挑战分类')
    args = parser.parse_args()
    if not (args.project / 'bsm/poi.py').is_file():
        parser.error('请在完整的安卓分支中运行，或用 --project 指定源码目录。')
    if not (args.install / 'maps/poi').is_dir():
        parser.error('--install 应指向包含 maps 子目录的电脑版安装目录。')
    for region in ('xysg', 'fls', 'xll'):
        if not (args.install / f'maps/cache/{region}_z7_d2.png').is_file():
            parser.error('缺少地图缓存，请先在电脑版打开三张地图并等待加载完成。')
    output = args.output.resolve()
    if output.exists():
        parser.error('输出已存在，请用 --output 指定新文件名。')
    output.parent.mkdir(parents=True, exist_ok=True)
    # This directory starts empty. Other files in the installation never enter the archive.
    with tempfile.TemporaryDirectory(dir=output.parent) as temp:
        folder = Path(temp) / 'atlas'
        folder.mkdir()
        cache = ROOT / 'generated' / 'private-icons' if args.extra_icons else None
        prepare(folder, args.install.resolve(), args.project.resolve(), cache)
        packed = Path(temp) / 'atlas.zip'
        with ZipFile(packed, 'x', compression=ZIP_DEFLATED, compresslevel=3) as archive:
            for file in sorted(folder.rglob('*')):
                if file.is_file():
                    archive.write(file, file.relative_to(folder).as_posix())
        with packed.open('rb') as src, output.open('xb') as dest:
            shutil.copyfileobj(src, dest)
    print('个人地图包', output, round(output.stat().st_size / 2**20, 2), 'MiB')


if __name__ == '__main__':
    main()

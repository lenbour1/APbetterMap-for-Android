"""Map personal POIs to the game's map sprites. Assets stay in the local atlas."""
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPException
from itertools import accumulate
from pathlib import Path
import json
import re
import shutil
from urllib.request import Request, urlopen

import cv2
import numpy as np

# Names and front/back map-node IDs checked against 素素地图 (CC BY-NC 4.0).
# https://lsxy.susudesu.com/data/map.json — entities.icon and entities.iconBg.
BOSS = {
    '巨刺凶鸟': '400064', '铁鬃霸主': '400062', '角斗蜥': '400069', '森彩灵蝶': '400065',
    '怯影之翼': '400079', '雷冠牦': '310054', '炎鬃霸主': '400092',
}
ELITE = {
    '菜鸡': '320010', '黄羽阿尔比': '500933', '音霸蛙': '320014', '晶晶萤': '320019',
    '雷雷云': '320020', '菇噜噜': '320011', '炎晶甲': '320009', '钻山蜥': '320007',
    '星鳐': '320008', '火岩卫': '320015', '蓝羽西格尼': '320012', '蓝晶刺': '500715',
    '羊面悍狼': '320018', '猎燃狂鲨': '320017', '利牙虎': '320016', '森境鹿': '500209',
    '暗夜守望者': '500816', '环影猴': '320023',
}
GODBOSS = {
    '幻域兽·柯瑞夏': '400085', '幻域兽·阿玛尔蒂亚': '400074',
}

# Only use a facility's material when the location itself is known.
MATERIAL = {
    '雾叶密林伐木场': 'wood05', '倚风林地采石场': 'stone04', '迹影崖谷采矿场': 'ore06',
    '倚风林地采矿场': 'ore05', '倚风林地星辉矿场': 'ore05', '缘岩山地星辉矿场': 'ore05',
}
FACILITIES = {
    '伐木场': ('wood03', 'collection08'), '采矿场': ('ore03', 'collection02'),
    '采石场': ('stone03', 'collection03'), '投食点': ('kibofeed', 'collection05'),
    '采集小屋': ('picking', 'collection01'), '元素祭坛': ('particle01', 'collection06'),
    '地区委托': ('jihuisuo', 'jihuisuobg'),
}
GATHERING = {
    '矿石': ('ore03', '星辉矿 风铜矿 闪锡矿 空铁矿 苍火黄矿 闪硝矿 焰光石矿 镜铁矿'),
    '石料': ('stone03', '尘石 坚岩 白英石 巨石'),
    '树木': ('wood03', '欣叶树 薰风树 悠荡树 派派树 派派树杆 秋橡树 树根障碍'),
    '灌木': ('collection08', '灌木'),
    '花卉': ('picking', '金露花 岚灵花 加杜莲 飞燕花'),
    '药材': ('picking', '水霖花 霜狼茅 余烬菇 空之莲 喵须草 震雷果 夜明菇 曼德龙草 薰影草'),
    '浆果': ('picking', '清月果 苦阳果 汁石 赤化汁石 红果 桃荔子 晶幽莓 斑红菇 雾荧蕈 焰哞哞的红果'),
    '食材': ('picking', '金麦 巨大金麦 金沙南瓜 狼椒 水灵瓜 鹰咬豆 糖心包菜 红茄 丰盈玉米 脆心红萝 新月薯'),
    '纤维': ('picking', '月麻 云棉 香蒲绒 纤羽叶'),
}
RESOURCES = {name: group for group, (_, names) in GATHERING.items() for name in names.split()}


def layer_for(point):
    name, kind = point.name, point.category
    if kind == '地区首领':
        return name
    if kind == '采集物':
        return RESOURCES.get(name, '其他采集物')
    if kind == '传送设施' and '简易节点' in name:
        return '简易节点'
    if kind == '商店' and name == '缇缇的惊喜收获':
        return '旅行商人'
    return kind


def load_catalog():
    try:
        data = json.loads(fetch('data/map.json', 32 * 1024**2))
        if data.get('format') != 'apmap/4':
            raise ValueError('素素地图数据版本不兼容')
        entities = data['entities']
        columns = dict(zip(entities['$col'], entities['c']))
        texts = data['i18n']['text']
        chinese = texts['c'][texts['$col'].index('chs')]
        names = [chinese[int(t[1:])] if isinstance(t, str) and re.fullmatch('@[0-9]+', t) else None
                 for t in columns['name']]
        paths = {}
        for kind, name, icon in zip(columns['kind'], names, columns['icon']):
            if not name or not isinstance(icon, int):
                continue
            if kind == 'item':
                name = name.removeprefix('普通')
            asset = data['assets'][icon]
            match = re.fullmatch(r'UI/Icon/(PetPixelIcon|Item|Readings|PetEgg|HeroM|MapNode)/'
                                 r'tex_icon_([a-zA-Z0-9_-]{1,60})(?:\.png)?', asset)
            if match:
                paths[kind, name] = match[1] + '/' + match[2] + '.webp'
        return spot_labels(data['spots'], names, columns['kind']), paths
    except (AttributeError, KeyError, ValueError, IndexError, TypeError, ImportError, OSError, HTTPException) as error:
        print('补充图层未能加载，继续使用电脑版图例。', type(error).__name__, flush=True)
        return {}, {}


def spot_labels(spots, names, kinds):
    # Site IDs repeat across regions. Never associate a duelist by name alone.
    tables = {'kiboDuel': 'duel', 'exploreChallenge': 'challenge', 'reading': 'reading',
              'chest': 'chest', 'dailyChest': 'chest', 'eggNest': 'egg'}
    result = {}
    for key, expected in tables.items():
        table = spots[key]
        columns = dict(zip(table['$col'], table['c']))

        def values(field):
            column = columns[field]
            return accumulate(column) if field in table['$d'] else column

        labels = {}
        for area, node, index in zip(values('area'), values('id'), values('e'), strict=True):
            label = names[index]
            if kinds[index] != expected or not label or len(label) > 100:
                continue
            prefix = 'world_reborn_pos' if key == 'dailyChest' else f'worldmap_{area // 1000}'
            labels[f'{prefix}.json:{node}'] = label
        result[key] = labels
    return result


def classify(point, labels):
    """Return the filter layer, its preference family, and the displayed name."""
    key, name, kind = point.id, point.name, point.category
    if kind == 'NPC' and labels.get('kiboDuel', {}).get(key) == name:
        return '奇波对决', kind, name
    if kind == '场景玩法' and key in labels.get('exploreChallenge', {}):
        return '挑战', '挑战', labels['exploreChallenge'][key]
    if kind == '采集物' and name == '金质宝箱':
        return '宝箱', '宝箱', labels.get('chest', {}).get(key, name)
    if kind == '宝箱刷新候选':
        name = labels.get('dailyChest', {}).get(key, name)
    if kind == '阅读物':
        title = labels.get('reading', {}).get(key, '')
        if title.endswith('·' + name):
            name = title
    if kind == '奇波蛋':
        egg = labels.get('eggNest', {}).get(key, '')
        if egg and egg.removesuffix('蛋') in name:
            name = egg
    return layer_for(point), kind, name


def map_node(kind, name, default):
    if kind == '普通生物' and name == '乌咪':
        return 'wumi', ''
    if kind == '地区首领':
        for roster, frame in ((BOSS, 'boss_02'), (ELITE, 'elite_02'), (GODBOSS, 'godboss_02')):
            if name in roster:
                return roster[name], frame
    if kind in FACILITIES:
        icon, frame = FACILITIES[kind]
        return MATERIAL.get(name, icon), frame
    if kind == '采集物':
        group = RESOURCES.get(name)
        if group:
            return GATHERING[group][0], ''
    if kind == '采集建筑' and name in MATERIAL:
        return MATERIAL[name], 'collection02'
    if kind == '场景玩法' and name == '传送石门':
        return 'playable_02', ''
    special = {'奇波对决中心': 'kiboduelpvpcenter', '采集建筑': 'collection01', '观景点': 'playable_01'}
    if default == 'mapnode_jihuisuo' and kind == '闪光调查点':
        # The purple guild symbol is a commission marker.
        return '', ''
    if kind == '传送设施' and '简易节点' in name:
        return 'cjcsd', ''
    if kind == '商店' and name == '缇缇的惊喜收获':
        return 'npcshop_traveler', ''
    return special.get(kind, default.removeprefix('mapnode_')), ''


def composite(dest, front, back):
    # Preserve the original aspect ratio of each layer, using straight alpha for PNG output.
    def plane(source, length):
        image = cv2.imdecode(np.fromfile(source, np.uint8), cv2.IMREAD_UNCHANGED)
        if image is None or image.ndim != 3 or image.shape[2] != 4:
            raise ValueError(f'Invalid game icon {source.name}')
        image = image.astype(np.float32) / 255
        image[:, :, :3] *= image[:, :, 3:]
        scale = length / max(image.shape[:2])
        image = cv2.resize(image, None, fx=scale, fy=scale, interpolation=cv2.INTER_LINEAR)
        h, w = image.shape[:2]
        y, x = (128-h)//2, (128-w)//2
        frame = np.zeros((128, 128, 4), np.float32)
        frame[y:y+h, x:x+w] = image
        return frame

    head = plane(front, 87 if any(t in back.name for t in ('boss', 'elite', 'kiboduel')) else 74)
    merged = head + plane(back, 128) * (1 - head[:, :, 3:])
    merged[:, :, :3] /= np.maximum(merged[:, :, 3:], 1e-6)
    ok, data = cv2.imencode('.png', np.clip(merged * 255 + .5, 0, 255).astype(np.uint8))
    if not ok:
        raise ValueError('无法生成图例')
    data.tofile(dest)


def local_icon(folder, icons, kind, name, poi):
    fallback = poi.CATEGORIES.get(kind, poi.FALLBACK)[0]
    icon, frame = map_node(kind, name, poi.GAME_ICONS.get(kind, ''))
    front = icons / 'game' / (icon if icon.startswith('build_') else 'mapnode_' + icon)
    front = front.with_suffix('.png')
    back = icons / 'game' / f'mapnode_{frame}.png'
    if frame and front.is_file() and back.is_file():
        target = folder / f'node_{icon}_{frame}.png'
        if not target.exists():
            composite(target, front, back)
        return target.name
    if not front.is_file():
        front = icons / (fallback + '.png')
    if not front.is_file():
        return ''
    if not (folder / front.name).exists():
        shutil.copyfile(front, folder / front.name)
    return front.name


SITE = 'https://lsxy.susudesu.com/'
ICON_KINDS = {'可捕捉奇波': 'pet', '奇波候选出生位置': 'pet', '普通生物': 'pet',
              '阅读物': 'reading', '精装典籍': 'reading', '采集物': 'item',
              '奇波对决': 'duel', '奇波蛋': 'egg', '地图标记': 'mark'}
MATERIAL_NAMES = {'星辉矿': '细碎的星结之辉', '焰光石矿': '焰光石原石', '白英石': '坚岩',
                  '悠荡树': '软木', '欣叶树': '软木', '派派树': '派派', '派派树杆': '派派'}


def icon_key(layer, kind, name):
    if kind == '采集物':
        name = MATERIAL_NAMES.get(name, name)
    return ICON_KINDS.get(layer, ICON_KINDS.get(kind)), name


def fetch(path, limit):
    request = Request(SITE + path, headers={'User-Agent': 'APbetterMap-Android/0.3.1 personal atlas',
                                            'Accept-Encoding': 'identity'})
    with urlopen(request, timeout=12) as response:
        data = response.read(limit + 1)
    if data.startswith(bytes.fromhex('28b52ffd')):
        try:
            from compression import zstd
        except ImportError:
            import zstandard
            data = zstandard.ZstdDecompressor().decompress(data, max_output_size=limit)
        else:
            data = zstd.decompress(data)
    if len(data) > limit:
        raise ValueError('响应超过限制')
    return data


def supplemental_icons(cache, layers, catalog):
    """Download only assets referenced by the user's map."""
    wanted = {icon_key(layer, category, name) for layer, (category, names) in layers.items()
              if layer in ICON_KINDS or category in ICON_KINDS for name in names}
    wanted.update(('pet', species) for category, names in layers.values() if category == '可捕捉奇波'
                  for name in names for species in name.split('、'))
    wanted.add(('item', '纤维'))
    paths = {key: catalog[key] for key in wanted if key in catalog}
    cache.mkdir(parents=True, exist_ok=True)

    def download(path):
        target = cache / Path(path).name
        try:
            if not target.is_file():
                data = fetch('assets/icon/' + path, 256 * 1024)
                if data[:4] != b'RIFF' or data[8:12] != b'WEBP':
                    return None
                with target.open('xb') as output:
                    output.write(data)
            image = cv2.imdecode(np.fromfile(target, np.uint8), cv2.IMREAD_UNCHANGED)
            if image is not None and max(image.shape[:2]) <= 160:
                if path.startswith('HeroM/') and (image.ndim != 3 or image.shape[2] != 4):
                    return None
                return target
        except (ValueError, OSError, HTTPException, cv2.error):
            return None
        return None

    requested = sorted(set(paths.values()))
    with ThreadPoolExecutor(max_workers=3) as pool:
        files = dict(zip(requested, pool.map(download, requested)))
    print('补充图标', sum(bool(p) for p in files.values()), '/', len(files), flush=True)
    result = {key: files[path] for key, path in paths.items() if files[path]}
    if ('item', '纤维') in result:
        for name in GATHERING['纤维'][1].split():
            result.setdefault(('item', name), result['item', '纤维'])
    return result


def legend(folder, icons, poi, layers, extra_cache, catalog):
    extra = supplemental_icons(extra_cache, layers, catalog) if catalog else {}
    duel_frame = icons / 'game' / 'mapnode_kiboduel.png'
    result = {}
    for key, (kind, names) in sorted(layers.items()):
        _, color, enabled = poi.CATEGORIES.get(kind, poi.FALLBACK)
        variants = {}
        lookups = dict.fromkeys(names)
        if kind == '可捕捉奇波' and extra:
            for name in names:
                for species in name.split('、'):
                    if ('pet', species) in extra:
                        lookups[species] = None
        for name in lookups:
            asset = extra.get(icon_key(key, kind, name))
            if key == '奇波对决' and duel_frame.is_file():
                if asset:
                    target = folder / f'node_{asset.stem}_kiboduel.png'
                    composite(target, asset, duel_frame)
                    variants[name] = target.name
                else:
                    if not (folder / duel_frame.name).is_file():
                        shutil.copyfile(duel_frame, folder / duel_frame.name)
                    variants[name] = duel_frame.name
            elif asset:
                if not (folder / asset.name).exists():
                    shutil.copyfile(asset, folder / asset.name)
                variants[name] = asset.name
            else:
                variants[name] = local_icon(folder, icons, kind, name, poi)
        # Show the most frequent icon from this layer in the filter menu.
        primary = max(names, key=names.get)
        icon = variants[primary]
        # A species may occur only in a mixed habitat. Keep its explicit icon for exact filters.
        alternates = {n: f for n, f in variants.items() if f and (f != icon or kind == '可捕捉奇波')}
        result[key] = [icon, color, enabled, kind, alternates]
    return result

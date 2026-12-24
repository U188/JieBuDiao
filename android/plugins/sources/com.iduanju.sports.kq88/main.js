// 赛事直播（原 88看球）· 体育直播 + 录像回放 · iDuanJu idj1 插件（type: video）
// 直播：/match/{联赛}/live + /live/{id}/source（掐头去尾 base64 的线路 JSON）
// 录像：/match/{联赛}/replay?page=N + /replay/{id}
// 两边的可用线路都是 play.88player.top/m3u8.html?url=<真实 m3u8>，再 302 到带签名的 CDN 地址
// （直播源里另有 streamer.st / sportsteam7777 等嵌入页线路，无直链，跳过）。
// 真机实测（2026-12-22）：CDN newtc-vod123ktv.123kq.live 连接全拒，play 里探活/解析
// 线路本身就杀线路（探活请求被拒后判死回落，最终无一可用）；故 play 不请求线路/CDN，
// 原 URL 直给播放器跟随 302，全部线路一次返回供播放器手动切换。
// 播放头只带 UA + Accept-Language、不带 Referer（*.123kq.live 拒绝外站 Referer，
// hello.ooo0ooo.top 缺 Accept-Language 返回 404）。
// 1.0.6 复测（2026-12-22，录像 148408，VM 经代理）：3 条线路均为
// hello.ooo0ooo.top 带 t/us/sign 签名（t 约 2.75 小时后过期，play 每次重拉详情页
// 取新签名），302 落点同为 newtc-vod123ktv.123kq.live（约 5066 个分片的完整
// playlist），现行播放头下每条持续拉 12 个分片（含中段/末段）全部 200；
// 缺 Accept-Language 时 hello 返回 404，带任何 Referer 时 CDN 返回 403，
// play.88player.top 包装页是 HTML 播放页而非 HLS，不能直给播放器。
// 三条线路共用同一 CDN 落点、仅路径/签名不同，未找到备用落点域名或更稳的
// URL 形态/播放头；VM 代理成功不推翻真机直连被拒的证据，真机仍未验证。
// 故 1.0.6 不探活、不预解析、不删线路，只在详情说明与线路组名提示
// 连不上/断线时切换下一条或稍后重试，不宣称已修复 CDN 连接问题。
// id 前缀：L=直播、R=录像（id 由插件自定义，宿主原样回传）。
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36';
const BASE = 'https://www.88kanqiu.xyz';
const LIVE_CATS = [['1', 'NBA'], ['2', 'CBA'], ['8', '英超'], ['9', '西甲'], ['10', '意甲'], ['14', '德甲'], ['12', '欧冠']];
const RP_CATS = [['1', 'NBA'], ['2', 'CBA'], ['8', '英超'], ['9', '西甲'], ['10', '意甲'], ['14', '德甲'], ['12', '欧冠']];
const LEAGUE_ID = { NBA: '1', CBA: '2', '英超': '8', '西甲': '9', '意甲': '10', '德甲': '14', '欧冠': '12', '中超': '7', WNBA: '20' };

function cats() {
  const out = [];
  LIVE_CATS.forEach(function (c) { out.push({ id: 'L' + c[0], name: c[1], group: '直播' }); });
  RP_CATS.forEach(function (c) { out.push({ id: 'R' + c[0], name: c[1], group: '录像' }); });
  return out;
}

function fail(code, msg) { throw host.error(code, msg); }
function dlog(m) { try { host.log('📝 ' + String(m).slice(0, 400)); } catch (_) {} }
function stripTags(s) { return String(s || '').replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim(); }
function validNum(id, label) { id = String(id || '').trim(); if (!/^\d{1,10}$/.test(id)) fail('E_PARSE', label + '编号无效'); return id; }
function absUrl(u) {
  u = String(u || '').trim();
  if (!u) return '';
  if (u.indexOf('//') === 0) return 'https:' + u;
  if (u.charAt(0) === '/') return BASE + u;
  return u;
}

// 日期转不补零的 M.D 前缀：接受「2026-12-22」分组日期与「12-26 20:30」game-time，
// 解析不出返回空串（不 fabricate 日期）。
function mdPrefix(s) {
  const m = String(s || '').trim().match(/^(?:\d{4}-)?(\d{1,2})-(\d{1,2})(?:\s|$)/);
  if (!m) return '';
  return parseInt(m[1], 10) + '.' + parseInt(m[2], 10);
}

// 标题统一清洗：「2026年12月21日 NBA常规赛 国王vs热火 全场录像回放」→「12.21 国王vs热火」，
// 被剥掉的联赛/轮次段（含【…】方括号前缀）回 author 保信息。dateHint 供直播
// （列表日期分组 / 详情 game-time）这类标题本身不带日期的场景拼 M.D 前缀。
// 无日期或无 vs 时回落为剥后缀（及方括号前缀）后的原标题，永不返回空串
// （入参本身为空除外，调用方另有兜底名）。
function cleanTitle(raw, dateHint) {
  const original = String(raw || '').replace(/\s+/g, ' ').trim();
  if (!original) return { title: '', author: '' };
  let s = original;
  let bracket = '';
  const bm = s.match(/^【([^】]+)】\s*/);
  if (bm) { bracket = bm[1].trim(); s = s.slice(bm[0].length); }
  // 剥回放类后缀（可能叠加，循环剥净）；剥空则回落原标题。
  let stripped = s;
  let prev = '';
  while (stripped !== prev) {
    prev = stripped;
    stripped = stripped.replace(/\s*(?:全场录像在线回放|全场录像回放|全场回放|录像回放|全场录像|在线回放)\s*$/, '').trim();
  }
  const fallback = stripped || original;
  let prefix = '';
  const dm = stripped.match(/\d{4}年(\d{1,2})月(\d{1,2})日/);
  if (dm) {
    prefix = parseInt(dm[1], 10) + '.' + parseInt(dm[2], 10);
    stripped = stripped.replace(dm[0], ' ').replace(/\s+/g, ' ').trim();
  } else {
    prefix = mdPrefix(dateHint);
  }
  const vm = stripped.match(/([^\s]+?)\s*(?:vs|VS|Vs|vS)\s*([^\s]+)/);
  if (!prefix || !vm) return { title: fallback, author: '' };
  const matchup = vm[1] + 'vs' + vm[2];
  // 对阵段之前的文本即联赛/轮次段；与方括号段互不包含时一并保留。
  const leagueSeg = stripped.slice(0, vm.index).trim();
  let author = leagueSeg;
  if (bracket && author.indexOf(bracket) < 0 && bracket.indexOf(author) < 0) {
    author = author ? bracket + ' ' + author : bracket;
  } else if (!author) {
    author = bracket;
  }
  return { title: prefix + ' ' + matchup, author: author };
}

async function http(url, opt) {
  opt = opt || {};
  const r = await host.http.request({
    url: url,
    method: 'GET',
    headers: Object.assign({ 'User-Agent': UA, Referer: BASE + '/' }, opt.headers || {}),
    responseType: 'text',
    timeout: opt.timeout || 12000
  });
  if (!r || r.status < 200 || r.status >= 300) fail('E_HTTP', '赛事直播源站返回 HTTP ' + ((r && r.status) || '?'));
  return r;
}

// 站点按 UA 下发两套版式（桌面 game-type / category-game-time，移动 center-block / game-time），两套都兼容。
function parseLiveList(html) {
  const items = [];
  const re = /<li class="list-group-item[^"]*">([\s\S]*?)<\/li>/g;
  let m;
  let date = '';
  while ((m = re.exec(String(html || '')))) {
    const whole = m[0];
    const b = m[1];
    if (whole.indexOf('live-list-group-time') >= 0) {
      const d = stripTags(b);
      if (/^\d{4}-\d{2}-\d{2}$/.test(d)) date = d;
      continue;
    }
    const idm = b.match(/\/live\/(\d+)\/play/);
    if (!idm) continue;
    const teams = [];
    const tre = /class="team-name"[^>]*>([\s\S]*?)<\/span>/g;
    let t;
    while ((t = tre.exec(b))) {
      const name = stripTags(t[1]);
      if (name) teams.push(name);
    }
    const league = stripTags((b.match(/class="game-type"[^>]*>([\s\S]*?)<\/span>/) || [])[1]
      || (b.match(/<span class="center-block">([\s\S]*?)<\/span>/) || [])[1] || '');
    const time = stripTags((b.match(/class="[^"]*game-time"[^>]*>([\s\S]*?)<\/(?:span|div)>/) || [])[1] || '');
    const payIdx = b.indexOf('pay-btn');
    const status = payIdx >= 0 ? stripTags(b.slice(payIdx).replace(/^[^>]*>/, '')).split(' ')[0].slice(0, 10) : '';
    // data-src 是真实队徽（src 才是 /static/img/default.png 懒加载占位）；个别队徽本身也是 default.png，跳过取下一张。
    let cover = '';
    const cre = /data-src="([^"]+)"/g;
    let cm;
    while ((cm = cre.exec(b))) {
      const c = cm[1].trim();
      if (c && c.indexOf('default.png') < 0) { cover = c; break; }
    }
    items.push({
      id: 'L' + idm[1],
      title: teams.length === 2 ? cleanTitle(teams.join('vs'), date).title
        : (teams.length ? teams.join('vs') : ('比赛 ' + idm[1])),
      cover: absUrl(cover),
      author: league,
      // 日期已进标题 M.D 前缀，remarks 只留时间+状态避免重复。
      remarks: [time, status].filter(Boolean).join(' ').slice(0, 40),
      orientation: 'landscape',
      isLive: true,
      // 内部元数据（enrich 匹配比分用，返回宿主前由 stripMeta 剥离）：
      // teams[0]=主队、teams[1]=客队（2026-12-23 与 ESPN homeAway 交叉实测全数一致）。
      _meta: { date: date, league: league, home: teams[0] || '', away: teams[1] || '', time: time }
    });
  }
  return items;
}

function parseReplayList(html) {
  const items = [];
  const re = /<li class="list-group-item[^"]*">([\s\S]*?)<\/li>/g;
  let m;
  while ((m = re.exec(String(html || '')))) {
    const b = m[1];
    const idm = b.match(/\/replay\/(\d+)/);
    if (!idm) continue;
    const tm = b.match(/<a href='\/replay\/\d+'>([\s\S]*?)<\/a>/) || b.match(/<a href="\/replay\/\d+">([\s\S]*?)<\/a>/);
    const title = stripTags(tm ? tm[1] : '');
    if (!title) continue;
    const cover = absUrl((b.match(/<img[^>]*src="([^"]+)"/) || [])[1] || '');
    const time = stripTags((b.match(/<span>([^<]*)<\/span>\s*<\/div>/) || [])[1] || '');
    const cleaned = cleanTitle(title);
    const item = {
      id: 'R' + idm[1],
      title: cleaned.title,
      cover: cover,
      remarks: time ? time.slice(0, 40) : '',
      orientation: 'landscape'
    };
    const fullDate = title.match(/(\d{4})年(\d{1,2})月(\d{1,2})日/);
    const isoDate = title.match(/(\d{4}-\d{2}-\d{2})/);
    if (fullDate || isoDate) item._meta = {
      date: isoDate ? isoDate[1] : fullDate[1] + '-' + String(fullDate[2]).padStart(2, '0') + '-' + String(fullDate[3]).padStart(2, '0'),
      time: time
    };
    if (cleaned.author) item.author = cleaned.author;
    items.push(item);
  }
  return items;
}

// 录像详情页里的线路：<a href="...m3u8.html?url=<encoded>">[高清1] xxx</a>
function parseReplayLinks(html) {
  const out = [];
  const re = /href="([^"]*m3u8\.html\?url=[^"]*)"[^>]*>([\s\S]*?)<\/a>/g;
  let m;
  while ((m = re.exec(String(html || '')))) {
    const enc = m[1].match(/[?&]url=([^&]+)/);
    if (!enc) continue;
    let target = '';
    try { target = decodeURIComponent(enc[1]); } catch (_) { continue; }
    if (!/^https:\/\//i.test(target)) continue;
    const rawName = stripTags(m[2]);
    const bracket = rawName.match(/^\[([^\]]+)\]/);
    const name = (bracket ? bracket[1] : rawName).trim() || ('线路' + (out.length + 1));
    out.push({ name: name.slice(0, 20), target: target });
  }
  return out;
}

// 录像分页：页面 pagination 带最大页码（实测 NBA 末页 334 页仅 2 条），以它判 hasMore；
// 无分页链接时才回落到「满页 30 条」启发式。
function replayHasMore(html, page, itemCount) {
  let max = 0;
  const re = /\/replay\?page=(\d+)/g;
  let m;
  while ((m = re.exec(String(html || '')))) max = Math.max(max, parseInt(m[1], 10) || 0);
  if (max > 0) return max > page;
  return itemCount >= 30;
}

// 详情 game-name 是「英超第17轮」「CBA常规赛」「欧冠联赛阶段 第7轮」这类带后缀文本，
// 精确查 LEAGUE_ID 会落空默认 NBA；按最长联赛名前缀匹配（WNBA 先于 NBA）。
function leagueIdFromName(name) {
  const n = String(name || '').trim();
  const keys = Object.keys(LEAGUE_ID).sort(function (a, b) { return b.length - a.length; });
  for (let i = 0; i < keys.length; i++) {
    if (n.indexOf(keys[i]) === 0) return LEAGUE_ID[keys[i]];
  }
  return '1';
}

// 并发池：最多 limit 条同时跑，结果按输入顺序返回，单条失败记 null 不拖垮全部。
async function mapLimit(list, limit, fn) {
  const out = new Array(list.length).fill(null);
  let next = 0;
  async function worker() {
    while (next < list.length) {
      const i = next++;
      try { out[i] = await fn(list[i], i); } catch (e) { out[i] = null; }
    }
  }
  const workers = [];
  for (let k = 0; k < Math.min(limit, list.length); k++) workers.push(worker());
  await Promise.all(workers);
  return out;
}


// ---- 赛事数据层（1.0.7 sports 适配）----
// 比分/节次：ESPN 公开接口（site.api.espn.com，免 key，2026-12-23 真连复核
// 六联赛 scoreboard/standings/news 均 200，证据 tools/video-kq88-sports-evidence-20261223.json）。
// 资讯：足球走懂球帝 api.dongqiudi.com 中文 tab（欧冠无专属 tab、NBA 无 tab，
// 这两项走 ESPN 英文 news）；懂球帝中文积分榜端点实测 403/404 不可用，
// 排名走 ESPN standings + 下方中文队名映射。CBA 无免费比分源，维持纯对阵。
// ESPN/懂球帝请求走 extHttp 独立路径，只带 UA + Accept-Language，绝不带 88 Referer。
// 排名/资讯按《赛事架构与逻辑全解》契约形状在插件内备数据层
// （standings: {leagueId, groups:[{name?,columns,rows:[{team,rank?,values}]}]}；
//  news: NewsItem {id,title,summary?,cover?,source?,publishedAt?,leagueId?}；
//  period 为纯文案）；宿主赛事页未落地前不改 type/capabilities、不新增对外导出。
const ESPN_LEAGUE = {
  NBA: { path: 'basketball/nba', soccer: false },
  '英超': { path: 'soccer/eng.1', soccer: true, dqdTab: 3 },
  '西甲': { path: 'soccer/esp.1', soccer: true, dqdTab: 5 },
  '意甲': { path: 'soccer/ita.1', soccer: true, dqdTab: 4 },
  '德甲': { path: 'soccer/ger.1', soccer: true, dqdTab: 6 },
  '欧冠': { path: 'soccer/uefa.champions', soccer: true }
};

// 中文队名（88 简称/懂球帝全称）→ ESPN displayName。NBA 30 队 +
// 英超/西甲/意甲各 20、德甲 18、欧冠参赛队（2026-12-23 证据名单）及常用别名。
const TEAM_EN = {
  // NBA
  '老鹰': 'Atlanta Hawks', '凯尔特人': 'Boston Celtics', '篮网': 'Brooklyn Nets',
  '黄蜂': 'Charlotte Hornets', '公牛': 'Chicago Bulls', '骑士': 'Cleveland Cavaliers',
  '独行侠': 'Dallas Mavericks', '小牛': 'Dallas Mavericks', '掘金': 'Denver Nuggets',
  '活塞': 'Detroit Pistons', '勇士': 'Golden State Warriors', '火箭': 'Houston Rockets',
  '步行者': 'Indiana Pacers', '快船': 'LA Clippers', '湖人': 'Los Angeles Lakers',
  '灰熊': 'Memphis Grizzlies', '热火': 'Miami Heat', '雄鹿': 'Milwaukee Bucks',
  '森林狼': 'Minnesota Timberwolves', '鹈鹕': 'New Orleans Pelicans', '尼克斯': 'New York Knicks',
  '雷霆': 'Oklahoma City Thunder', '魔术': 'Orlando Magic', '76人': 'Philadelphia 76ers',
  '太阳': 'Phoenix Suns', '开拓者': 'Portland Trail Blazers', '国王': 'Sacramento Kings',
  '马刺': 'San Antonio Spurs', '猛龙': 'Toronto Raptors', '爵士': 'Utah Jazz',
  '奇才': 'Washington Wizards',
  // 英超
  '阿森纳': 'Arsenal', '曼城': 'Manchester City', '布莱顿': 'Brighton & Hove Albion',
  '利物浦': 'Liverpool', '利兹联': 'Leeds United', '布伦特福德': 'Brentford',
  '阿斯顿维拉': 'Aston Villa', '维拉': 'Aston Villa', '纽卡斯尔': 'Newcastle United',
  '纽卡斯尔联': 'Newcastle United', '赫尔城': 'Hull City', '切尔西': 'Chelsea',
  '伯恩茅斯': 'AFC Bournemouth', '热刺': 'Tottenham Hotspur', '托特纳姆热刺': 'Tottenham Hotspur',
  '诺丁汉森林': 'Nottingham Forest', '埃弗顿': 'Everton', '考文垂': 'Coventry City',
  '桑德兰': 'Sunderland', '富勒姆': 'Fulham', '水晶宫': 'Crystal Palace',
  '伊普斯维奇': 'Ipswich Town', '曼联': 'Manchester United',
  // 西甲
  '巴塞罗那': 'Barcelona', '巴萨': 'Barcelona', '皇家马德里': 'Real Madrid', '皇马': 'Real Madrid',
  '马德里竞技': 'Atlético Madrid', '马竞': 'Atlético Madrid', '皇家贝蒂斯': 'Real Betis',
  '贝蒂斯': 'Real Betis', '塞维利亚': 'Sevilla', '毕尔巴鄂竞技': 'Athletic Club',
  '毕尔巴鄂': 'Athletic Club', '比利亚雷亚尔': 'Villarreal', '皇家社会': 'Real Sociedad',
  '阿拉维斯': 'Alavés', '西班牙人': 'Espanyol', '巴列卡诺': 'Rayo Vallecano',
  '桑坦德竞技': 'Racing Santander', '拉科鲁尼亚': 'Deportivo', '奥萨苏纳': 'Osasuna',
  '瓦伦西亚': 'Valencia', '赫塔费': 'Getafe', '塞尔塔': 'Celta Vigo',
  '莱万特': 'Levante', '埃尔切': 'Elche', '马拉加': 'Málaga',
  // 意甲
  '拉齐奥': 'Lazio', '国际米兰': 'Internazionale', '国米': 'Internazionale',
  'AC米兰': 'AC Milan', '米兰': 'AC Milan', '罗马': 'AS Roma', '科莫': 'Como',
  '尤文图斯': 'Juventus', '尤文': 'Juventus', '弗罗西诺内': 'Frosinone',
  '博洛尼亚': 'Bologna', '亚特兰大': 'Atalanta', '那不勒斯': 'Napoli',
  '都灵': 'Torino', '蒙扎': 'Monza', '卡利亚里': 'Cagliari', '热那亚': 'Genoa',
  '萨索洛': 'Sassuolo', '莱切': 'Lecce', '佛罗伦萨': 'Fiorentina',
  '乌迪内斯': 'Udinese', '威尼斯': 'Venezia', '帕尔马': 'Parma',
  // 德甲
  '勒沃库森': 'Bayer Leverkusen', '弗赖堡': 'SC Freiburg', '多特蒙德': 'Borussia Dortmund',
  '拜仁慕尼黑': 'Bayern Munich', '拜仁': 'Bayern Munich', 'RB莱比锡': 'RB Leipzig',
  '莱比锡': 'RB Leipzig', '奥格斯堡': 'FC Augsburg', '埃尔沃斯贝格': 'SV Elversberg',
  '法兰克福': 'Eintracht Frankfurt', '霍芬海姆': 'TSG Hoffenheim',
  '云达不莱梅': 'Werder Bremen', '不莱梅': 'Werder Bremen', '科隆': 'FC Cologne',
  '美因茨': 'Mainz', '斯图加特': 'VfB Stuttgart', '汉堡': 'Hamburg SV',
  '帕德博恩': 'SC Paderborn 07', '沙尔克04': 'Schalke 04', '柏林联合': '1. FC Union Berlin',
  '门兴格拉德巴赫': 'Borussia Mönchengladbach', '门兴': 'Borussia Mönchengladbach',
  // 欧冠其余参赛队
  '巴黎圣日耳曼': 'Paris Saint-Germain', '巴黎': 'Paris Saint-Germain',
  '葡萄牙体育': 'Sporting CP', '加拉塔萨雷': 'Galatasaray', '波尔图': 'FC Porto',
  '布鲁日': 'Club Brugge', '费内巴切': 'Fenerbahce', '费耶诺德': 'Feyenoord Rotterdam',
  '顿涅茨克矿工': 'Shakhtar Donetsk', '林茨': 'LASK Linz', '维京': 'Viking FK',
  '博德闪耀': 'Bodo/Glimt', '朗斯': 'RC Lens', 'PSV埃因霍温': 'PSV Eindhoven',
  '埃因霍温': 'PSV Eindhoven', '布拉格斯拉维亚': 'Slavia Prague',
  '雅典AEK': 'AEK Athens', '沙巴巴库': 'Sabah FK', '布拉迪斯拉发': 'Slovan Bratislava'
};
// ESPN displayName → 中文名（排名数据层用；同名多别名时取先入者）。
const TEAM_ZH = {};
Object.keys(TEAM_EN).forEach(function (zh) { if (!TEAM_ZH[TEAM_EN[zh]]) TEAM_ZH[TEAM_EN[zh]] = zh; });

function leagueKeyOf(label) {
  const n = String(label || '').trim();
  const keys = Object.keys(ESPN_LEAGUE).sort(function (a, b) { return b.length - a.length; });
  for (let i = 0; i < keys.length; i++) if (n.indexOf(keys[i]) === 0) return keys[i];
  return '';
}

// 独立外部请求路径：不带 88 Referer（也不带任何 Referer），失败抛错由调用方整段降级。
async function extJson(url) {
  const r = await host.http.request({
    url: url, method: 'GET',
    headers: { 'User-Agent': UA, 'Accept-Language': 'zh-CN,zh;q=0.9' },
    responseType: 'text', timeout: 6000
  });
  if (!r || r.status < 200 || r.status >= 300) throw new Error('ext HTTP ' + ((r && r.status) || '?'));
  return JSON.parse(String(r.body || ''));
}

// 北京时间今天（YYYY-MM-DD），不依赖宿主时区。
function beijingToday() {
  return new Date(Date.now() + 8 * 3600 * 1000).toISOString().slice(0, 10);
}
function shiftDate(ymd, days) {
  const t = Date.parse(ymd + 'T00:00:00Z');
  if (!isFinite(t)) return '';
  return new Date(t + days * 86400000).toISOString().slice(0, 10);
}
function beijingDateOf(isoUtc) {
  const t = Date.parse(String(isoUtc || ''));
  if (!isFinite(t)) return '';
  return new Date(t + 8 * 3600 * 1000).toISOString().slice(0, 10);
}

// ESPN status → period 纯文案；未开赛（pre）返回空串，调用方不写比分（未知不是 0）。
function periodText(ev, soccer) {
  const st = (ev && ev.status) || {};
  const type = st.type || {};
  if (type.state === 'pre') return '';
  if (type.state === 'post') return '已结束';
  if (type.state !== 'in') return '';
  if (soccer) {
    const clock = String(st.displayClock || '').trim();
    if (type.name === 'STATUS_HALFTIME') return '中场休息';
    return clock ? ('进行中 ' + clock) : '进行中';
  }
  const p = Number(st.period) || 0;
  const clock = String(st.displayClock || '').trim();
  if (type.name === 'STATUS_HALFTIME') return '中场休息';
  if (p > 4) return '加时' + (p - 4 > 1 ? (p - 4) : '') + (clock ? ' ' + clock : '');
  return (p ? '第' + p + '节' : '进行中') + (clock ? ' ' + clock : '');
}

// 在 ESPN events 里按主客队（88 首队=主队，已与 ESPN homeAway 交叉实测一致）
// + 北京日期同日匹配一场比赛。88 分组日期与 ESPN 事件北京日期本应同日，
// 不开 ±1 天窗口、不接受主客互换：同一对阵三天内打两场（背靠背/主客场连打）
// 时，窗口+互换会把昨日已结束比分挂到明日未开赛场次上。
// 返回 {homeScore, awayScore, period}（按 88 队序）；未开赛/匹配不上返回 null。
function matchScore(meta, events, soccer) {
  const homeEn = TEAM_EN[meta.home];
  const awayEn = TEAM_EN[meta.away];
  if (!homeEn || !awayEn || !meta.date) return null;
  for (let i = 0; i < events.length; i++) {
    const ev = events[i] || {};
    if (beijingDateOf(ev.date) !== meta.date) continue;
    const comps = ((ev.competitions || [])[0] || {}).competitors || [];
    let home = null, away = null;
    comps.forEach(function (c) {
      if (c.homeAway === 'home') home = c;
      if (c.homeAway === 'away') away = c;
    });
    if (!home || !away) continue;
    if ((home.team || {}).displayName !== homeEn) continue;
    if ((away.team || {}).displayName !== awayEn) continue;
    const period = periodText(ev, soccer);
    // 未开赛/无比分：不写 0 分，但也不终止扫描——同日同对阵若还有进行中/
    // 已结束事件（重复事件等），须继续找，不能被先命中的 pre 挡住。
    const hasScore = home.score != null && away.score != null && home.score !== '' && away.score !== '';
    return { homeScore: hasScore ? String(home.score) : '', awayScore: hasScore ? String(away.score) : '', period: period,
      homeId: home.team && home.team.id ? String(home.team.id) : '', awayId: away.team && away.team.id ? String(away.team.id) : '' };
  }
  return null;
}

// 给直播列表挂比分：只查北京日期 ±1 天内的场次（更远的未开赛无比分可挂），
// 按联赛分组、每联赛按日期窗口取 scoreboard（dates=YYYYMMDD）。取数窗口
// ±1 天只为覆盖 ESPN dates 的时区口径（北京清晨场次落在美东前一日），
// 匹配本身由 matchScore 严格同北京日期+主客序，不会跨日错挂。
// 任何失败整段降级为原纯对阵显示：不抛错、不阻塞、不产生空楼层。
async function enrichItems(items) {
  try {
    const today = beijingToday();
    const near = [shiftDate(today, -1), today, shiftDate(today, 1)];
    const byLeague = {};
    (items || []).forEach(function (it) {
      const meta = it && it._meta;
      if (!meta || near.indexOf(meta.date) < 0) return;
      const key = leagueKeyOf(meta.league);
      if (!key) return; // CBA 等无源联赛维持纯对阵
      (byLeague[key] = byLeague[key] || []).push(it);
    });
    const keys = Object.keys(byLeague);
    await mapLimit(keys, 3, async function (key) {
      const cfg = ESPN_LEAGUE[key];
      const dates = {};
      byLeague[key].forEach(function (it) {
        [-1, 0, 1].forEach(function (d) { dates[shiftDate(it._meta.date, d).replace(/-/g, '')] = 1; });
      });
      const lists = await mapLimit(Object.keys(dates), 3, async function (ymd) {
        const j = await extJson('https://site.api.espn.com/apis/site/v2/sports/' + cfg.path + '/scoreboard?dates=' + ymd);
        return (j && j.events) || [];
      });
      const events = [];
      const seenEv = {};
      lists.forEach(function (list) {
        (list || []).forEach(function (ev) {
          if (ev && ev.id && !seenEv[ev.id]) { seenEv[ev.id] = 1; events.push(ev); }
        });
      });
      byLeague[key].forEach(function (it) {
        const hit = matchScore(it._meta, events, cfg.soccer);
        if (hit) {
          if (hit.period && hit.homeScore && hit.awayScore) it._score = hit;
          if (hit.homeId && hit.awayId) it._teamIds = { home: hit.homeId, away: hit.awayId };
          if (it._score) it.remarks = (hit.homeScore + '-' + hit.awayScore + ' ' + hit.period).slice(0, 40);
        }
      });
    });
  } catch (e) { dlog('比分 enrich 降级：' + ((e && e.message) || e)); }
  return items;
}

// 返回宿主前剥离内部字段（_meta/_score 不外泄）。
function stripMeta(items) {
  (items || []).forEach(function (it) { if (it) { delete it._meta; delete it._score; delete it._teamIds; } });
  return items;
}

// 排名数据层（契约 standings 形状，未对外导出）：ESPN standings + 中文队名。
async function fetchStandings(leagueKey) {
  const cfg = ESPN_LEAGUE[leagueKey];
  if (!cfg) return null;
  const j = await extJson('https://site.api.espn.com/apis/v2/sports/' + cfg.path + '/standings');
  const statCols = cfg.soccer
    ? [['wins', '胜'], ['ties', '平'], ['losses', '负'], ['pointsFor', '进球'], ['pointDifferential', '净胜'], ['points', '积分']]
    : [['wins', '胜'], ['losses', '负'], ['winPercent', '胜率'], ['gamesBehind', '胜差']];
  const groups = ((j && j.children) || []).map(function (child) {
    const entries = (((child || {}).standings || {}).entries) || [];
    return {
      name: (child && child.name) || undefined,
      columns: statCols.map(function (c) { return { key: c[0], label: c[1] }; }),
      // entries 不是名次序（实测 NBA 东部前三为雄鹿 5-26、奇才、黄蜂等垫底队），
      // 名次只能取 stats：足球 rank、NBA playoffSeed。按名次升序排，rank 取
      // 该值本身；无名次 stat 的行排末尾且 rank 缺省，不用数组下标 fabricate。
      rows: entries.map(function (en, i) {
        const values = {};
        let rank = null;
        (en.stats || []).forEach(function (st) {
          if (!st || !st.name) return;
          values[st.name] = st.displayValue != null ? st.displayValue : st.value;
          if (st.name === 'rank' || st.name === 'playoffSeed') {
            const n = Number(st.value != null ? st.value : st.displayValue);
            if (isFinite(n) && n > 0 && (st.name === 'rank' || rank == null)) rank = n;
          }
        });
        const enName = ((en.team || {}).displayName) || '';
        return {
          team: { id: String((en.team || {}).id || ''), name: TEAM_ZH[enName] || enName, logo: (en.team || {}).logo || undefined },
          rank: rank == null ? undefined : rank,
          values: values,
          _ord: i
        };
      }).sort(function (a, b) {
        const ra = a.rank == null ? Infinity : a.rank;
        const rb = b.rank == null ? Infinity : b.rank;
        return ra !== rb ? ra - rb : a._ord - b._ord;
      }).map(function (row) { delete row._ord; return row; })
    };
  }).filter(function (g) { return g.rows.length; });
  return groups.length ? { leagueId: leagueKey, groups: groups } : null;
}

// 资讯数据层（契约 NewsItem 形状，未对外导出）：足球走懂球帝中文 tab
// （过滤置顶条，其 published_at 可为未来日期），NBA/欧冠走 ESPN news。
async function fetchNews(leagueKey) {
  const cfg = ESPN_LEAGUE[leagueKey];
  if (!cfg) return [];
  if (cfg.dqdTab) {
    const j = await extJson('https://api.dongqiudi.com/app/tabs/iphone/' + cfg.dqdTab + '.json?mark=gif');
    const arts = ((j && j.articles) || []).filter(function (a) { return a && !a.top && a.title; });
    return arts.map(function (a) {
      const t = Date.parse(String(a.created_at || a.published_at || '').replace(' ', 'T') + '+08:00');
      return {
        id: String(a.id || ''), title: String(a.title),
        cover: a.thumb || undefined, source: '懂球帝',
        publishedAt: isFinite(t) ? t : undefined, leagueId: leagueKey
      };
    });
  }
  const j = await extJson('https://site.api.espn.com/apis/site/v2/sports/' + cfg.path + '/news');
  return ((j && j.articles) || []).filter(function (a) { return a && a.headline; }).map(function (a, i) {
    const t = Date.parse(String(a.published || ''));
    return {
      id: String(a.id || (leagueKey + '-' + i)), title: String(a.headline),
      summary: a.description || undefined, source: 'ESPN',
      publishedAt: isFinite(t) ? t : undefined, leagueId: leagueKey
    };
  });
}

function streamHeaders() {
  return { 'User-Agent': UA, 'Accept-Language': 'zh-CN,zh;q=0.9' };
}

async function liveLinks(id) {
  const r = await http(BASE + '/live/' + id + '/source?share_id=', { headers: { Referer: BASE + '/live/' + id + '/play' } });
  let j = null;
  try { j = JSON.parse(String(r.body || '')); } catch (_) { j = null; }
  if (!j || !j.data) fail('E_NOT_FOUND', '这场比赛暂无直播信号');
  let info = null;
  try {
    const core = String(j.data).slice(6, -2);
    info = JSON.parse(host.codec.convert(core, 'base64', 'utf8'));
  } catch (e) {
    fail('E_PARSE', '直播信号解析失败');
  }
  return (info && info.links) || [];
}

const legacy = {
  async home() {
    let nbaError = null;
    try {
      const r = await http(BASE + '/match/1/live');
      const items = parseLiveList(r.body);
      if (items.length) return { categories: cats(), items: stripMeta(await enrichItems(items)) };
    } catch (e) { nbaError = e; dlog('NBA 直播拉取失败，尝试其他联赛'); }
    // NBA 当日无比赛（或拉取失败）：按既有联赛顺序并发（≤3）合并其他直播，去重限量 30。
    const rest = LIVE_CATS.slice(1);
    const lists = await mapLimit(rest, 3, async function (c) {
      const r = await http(BASE + '/match/' + c[0] + '/live');
      return parseLiveList(r.body);
    });
    const seen = {};
    const merged = [];
    lists.forEach(function (list) {
      (list || []).forEach(function (it) {
        if (merged.length < 30 && !seen[it.id]) { seen[it.id] = 1; merged.push(it); }
      });
    });
    if (merged.length) return { categories: cats(), items: stripMeta(await enrichItems(merged)) };
    // 全部联赛都无直播：回落录像（按录像联赛顺序取第一个非空列表）。
    for (let i = 0; i < RP_CATS.length; i++) {
      try {
        const r = await http(BASE + '/match/' + RP_CATS[i][0] + '/replay?page=1');
        const items = parseReplayList(r.body).slice(0, 30);
        if (items.length) return { categories: cats(), items: items };
      } catch (e) { dlog('录像回落拉取失败 ' + RP_CATS[i][1]); }
    }
    if (nbaError) throw nbaError;
    return { categories: cats(), items: [] };
  },

  async category({ id = 'L1', page = 1 }) {
    const cid = String(id || 'L1');
    const m = cid.match(/^([LR])(\d{1,3})$/);
    if (!m) fail('E_PARSE', '分类无效');
    const kind = m[1];
    const lid = m[2];
    const p = Math.max(1, Number(page) || 1);
    if (kind === 'L') {
      if (p > 1) return { items: [], page: p, hasMore: false };
      const r = await http(BASE + '/match/' + lid + '/live');
      return { items: stripMeta(await enrichItems(parseLiveList(r.body))), page: 1, hasMore: false };
    }
    const r = await http(BASE + '/match/' + lid + '/replay?page=' + p);
    const items = parseReplayList(r.body);
    return { items: items, page: p, hasMore: replayHasMore(r.body, p, items.length) };
  },

  async detail({ id }) {
    id = String(id || '').trim();
    const kind = id.charAt(0);
    const num = validNum(id.slice(1), kind === 'L' ? '比赛' : '录像');

    if (kind === 'L') {
      const r = await http(BASE + '/live/' + num + '/play');
      const h = String(r.body || '');
      const league = stripTags((h.match(/class="game-name"[^>]*>([\s\S]*?)<\/p>/) || [])[1] || '');
      const time = stripTags((h.match(/class="game-time"[^>]*>([\s\S]*?)<\/p>/) || [])[1] || '');
      // game-time「12-26 20:30」作日期提示，标题拼「12.26 」前缀且 vs 去空格。
      let title = cleanTitle(stripTags((h.match(/<title>([\s\S]*?)<\/title>/) || [])[1] || '').split('_')[0], time).title;
      if (!title) title = '比赛 ' + num;
      const status = stripTags((h.match(/class="game-status[^"]*"[^>]*>([\s\S]*?)<\/p>/) || [])[1] || '');
      const logoTag = h.match(/<img[^>]*team-logo[^>]*>/);
      const cover = logoTag ? absUrl((logoTag[0].match(/src="([^"]+)"/) || [])[1] || '') : '';
      let seasons = [];
      let scoreText = '';
      const lid = leagueIdFromName(league);
      try {
        const lr = await http(BASE + '/match/' + lid + '/live');
        const all = parseLiveList(lr.body);
        await enrichItems(all);
        const self = all.filter(function (x) { return x.id === id; })[0];
        if (self && self._score) scoreText = self._score.homeScore + '-' + self._score.awayScore + ' ' + self._score.period;
        seasons = stripMeta(all.filter(function (x) { return x.id !== id; }).slice(0, 30));
      } catch (_) { dlog('相关比赛拉取失败'); }
      return {
        id: id,
        title: title,
        cover: cover,
        desc: [league, time, scoreText || status, '连不上或断线请切换下一条线路或稍后重试'].filter(Boolean).join(' · '),
        isLive: true,
        lines: [{ name: '直播', episodes: [{ id: id, name: status || '直播' }] }],
        seasons: seasons
      };
    }

    if (kind !== 'R') fail('E_PARSE', '条目编号无效');
    const rr = await http(BASE + '/replay/' + num);
    const rh = String(rr.body || '');
    const rraw = stripTags((rh.match(/<h3[^>]*class="[^"]*playback-detail-title[^"]*"[^>]*>([\s\S]*?)<\/h3>/) || [])[1] || '')
      || stripTags((rh.match(/<title>([\s\S]*?)<\/title>/) || [])[1] || '').split('_')[0]
      || ('录像 ' + num);
    const rcleaned = cleanTitle(rraw);
    const rtitle = rcleaned.title || rraw;
    const rcover = absUrl((rh.match(/<img[^>]*style="width:200px"[^>]*src="([^"]+)"/) || [])[1]
      || (rh.match(/<img[^>]*src="([^"]+)"[^>]*style="width:200px"/) || [])[1] || '');
    const links = parseReplayLinks(rh);
    if (!links.length) fail('E_NOT_FOUND', '这场录像暂无可播放线路');
    const episodes = links.map(function (l, i) { return { id: 'R' + num + '|' + i, name: l.name }; });
    const detail = {
      id: id,
      title: rtitle,
      cover: rcover,
      desc: '全场录像回放 · 共 ' + links.length + ' 条线路 · 连不上或断线请切换下一条线路或稍后重试',
      lines: [{ name: '高清（断线换下一条）', episodes: episodes }]
    };
    if (rcleaned.author) detail.author = rcleaned.author;
    return detail;
  },

  async play({ id, episodeId }) {
    id = String(id || '').trim();
    const kind = id.charAt(0);

    if (kind === 'L') {
      const num = validNum(id.slice(1), '比赛');
      const links = await liveLinks(num);
      // 筛可用候选（88player 包装的 https 直链）并封顶 8 条，按 target 去重后
      // 原 URL 直给播放器（不探活、不过滤，见文件头真机 CDN 连接全拒说明）。
      const candidates = [];
      for (let i = 0; i < links.length && candidates.length < 8; i++) {
        const l = links[i] || {};
        const u = String(l.url || '');
        const m = u.match(/play\.88player\.top\/m3u8\.html\?url=([^&#]+)/);
        if (!m) continue;
        let target = '';
        try { target = decodeURIComponent(m[1]); } catch (_) { continue; }
        if (!/^https:\/\//i.test(target)) continue;
        candidates.push({ name: String(l.name || ('线路' + (i + 1))).slice(0, 20), target: target });
      }
      const streams = [];
      const seen = {};
      candidates.forEach(function (c) {
        if (seen[c.target]) return;
        seen[c.target] = 1;
        streams.push({ name: c.name, url: c.target, format: 'hls', headers: streamHeaders() });
      });
      if (!streams.length) fail('E_NOT_FOUND', '这场比赛暂无可用直播线路（可能已结束，可看录像）');
      return { streams: streams };
    }

    if (kind !== 'R') fail('E_PARSE', '条目编号无效');
    let num = validNum(id.slice(1), '录像');
    let idx = 0;
    const parts = String(episodeId || '').split('|');
    if (/^[LR]?\d{1,10}$/.test(parts[0] || '')) num = validNum(String(parts[0]).replace(/^[LR]/, ''), '录像');
    if (parts.length > 1) idx = Math.max(0, parseInt(parts[1], 10) || 0);
    const r = await http(BASE + '/replay/' + num);
    const links = parseReplayLinks(r.body);
    if (!links.length) fail('E_NOT_FOUND', '这场录像暂无可播放线路');
    // 选定线路居首、其余按原顺序，按 target 去重后全部一次返回供播放器手动
    // 切换（不逐条解析/探活、不做失效回落，见文件头真机 CDN 连接全拒说明）。
    const start = idx < links.length ? idx : 0;
    const order = [start];
    links.forEach(function (_, i) { if (i !== start) order.push(i); });
    const streams = [];
    const seen = {};
    order.forEach(function (i) {
      const l = links[i];
      if (seen[l.target]) return;
      seen[l.target] = 1;
      streams.push({ name: l.name, url: l.target, format: 'hls', headers: streamHeaders() });
    });
    return { streams: streams };
  }
};

const SPORTS_LEAGUES = [
  ['1', 'NBA'], ['2', 'CBA'], ['8', '英超'], ['9', '西甲'], ['10', '意甲'], ['14', '德甲'], ['12', '欧冠']
];
const SPORTS_BY_NAME = SPORTS_LEAGUES.reduce((m, x) => { m[x[1]] = x[0]; return m; }, {});
const SPORTS_SCHEMA_VERSION = 1;
const SPORTS_CAPABILITIES = Object.freeze(['leagues', 'matches', 'match', 'play', 'replays', 'team', 'player']);
const SPORTS_REFRESH = Object.freeze({ liveRefreshSec: 60, idleRefreshSec: 600, minIntervalSec: 30 });
function sportsText(v) { return String(v == null ? '' : v).trim().slice(0, 200); }
function sportsUrl(v) { return String(v == null ? '' : v).trim(); }
function sportsKind(id) {
  const value = sportsText(id);
  return value.charAt(0) === 'L' || value.charAt(0) === 'R' ? value.charAt(0) : '';
}
function sportsStableId(kind, rawId) {
  const value = sportsText(rawId);
  if (!value) return '';
  const prefix = kind === 'L' || kind === 'R' ? kind : sportsKind(value);
  const numeric = value.replace(/^[LR]/, '');
  return prefix && /^\d{1,10}$/.test(numeric) ? prefix + numeric : '';
}
function sportsLeagueIdFromName(name) {
  const value = sportsText(name);
  const names = Object.keys(SPORTS_BY_NAME).sort((a, b) => b.length - a.length);
  for (const leagueName of names) if (value.indexOf(leagueName) === 0) return SPORTS_BY_NAME[leagueName];
  return '';
}
function sportsStatus(item, kind) {
  if (kind === 'L') return 'live';
  if (kind === 'R') return 'finished';
  if (item && item.isLive === true) return 'live';
  return 'unknown';
}
function sportsSides(title) {
  const s = sportsText(title).replace(/^\d{1,2}\.\d{1,2}\s*/, '');
  const p = s.split(/\s+vs\s+|\s+VS\s+|对阵/);
  return { home: sportsText(p[0]), away: sportsText(p[1]) };
}
function sportsLines(kind, matchId, rows) {
  const seen = {};
  return (rows || []).map((row, index) => {
    const rawId = sportsText(row && row.id);
    if (!rawId) return null;
    const id = kind === 'R'
      ? (rawId.indexOf(matchId + '|') === 0 ? rawId : `${matchId}|${index}`)
      : matchId;
    const lineKind = row && row.kind === 'replay' ? 'replay' : row && row.kind === 'live' ? 'live' : kind === 'R' ? 'replay' : 'live';
    if (seen[id]) return null;
    seen[id] = 1;
    return { id: id, name: sportsText(row && row.name) || '线路', kind: lineKind };
  }).filter(Boolean);
}
function sportsMatch(item, leagueId, lines, kind) {
  const id = sportsStableId(kind, item && item.id);
  if (!id) return null;
  const sides = sportsSides(item.title);
  const title = sportsText(item.title) || `比赛 ${id}`;
  const match = {
    id: id,
    leagueId: sportsText(leagueId) || undefined,
    leagueName: sportsText(item.author) || undefined,
    title: title,
    status: sportsStatus(item, kind),
    period: sportsText(item.remarks) || undefined,
    hasLive: kind === 'L',
    hasReplay: kind === 'R',
    lines: sportsLines(kind, id, lines),
  };
  if (sides.home) match.home = Object.assign({ name: sides.home }, item._teamIds && item._teamIds.home ? { id: item._teamIds.home } : {});
  if (sides.away) match.away = Object.assign({ name: sides.away }, item._teamIds && item._teamIds.away ? { id: item._teamIds.away } : {});
  const startAt = sportsStartAt(item, kind);
  if (startAt) match.startAt = startAt;
  return match;
}
// Only serialize an instant when the source supplied a parseable date and time.
function sportsStartAt(item, kind) {
  const meta = item && item._meta;
  let date = meta && meta.date;
  let time = meta && meta.time;
  if (!date || !time) return undefined;
  const tm = String(time).match(/(\d{1,2}):(\d{2})/);
  if (!tm || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return undefined;
  const ms = Date.parse(date + 'T' + String(tm[1]).padStart(2, '0') + ':' + tm[2] + ':00+08:00');
  return isFinite(ms) && ms > 0 ? ms : undefined;
}
function sportsDate(item) {
  const meta = item && item._meta;
  if (meta && meta.date) return meta.date;
  const raw = sportsText(item && item.title);
  const full = raw.match(/(\d{4})年(\d{1,2})月(\d{1,2})日/);
  const iso = raw.match(/(\d{4}-\d{2}-\d{2})/);
  if (iso) return iso[1];
  return full ? full[1] + '-' + String(full[2]).padStart(2, '0') + '-' + String(full[3]).padStart(2, '0') : '';
}
function espnTeams(j) {
  const rows = [];
  function walk(value) {
    if (!value || typeof value !== 'object') return;
    if (Array.isArray(value)) { value.forEach(walk); return; }
    if (value.team && value.team.id) rows.push(value.team);
    else if (value.id && (value.displayName || value.name)) rows.push(value);
    Object.keys(value).forEach(k => { if (k !== 'team') walk(value[k]); });
  }
  walk(j);
  const seen = {};
  return rows.filter(t => { const id = String(t.id || ''); if (!id || seen[id]) return false; seen[id] = 1; return true; });
}
async function findEspnTeamId(cfg, zhName) {
  const en = TEAM_EN[zhName];
  if (!en) return '';
  const j = await extJson('https://site.api.espn.com/apis/site/v2/sports/' + cfg.path + '/teams?limit=1000');
  const hit = espnTeams(j).find(t => String(t.displayName || t.name || '') === en);
  return hit ? String(hit.id) : '';
}
function espnRecord(team) {
  const stats = (team.record && team.record.items) || [];
  const summary = stats.map(x => x.summary).find(Boolean);
  return summary || (team.record && team.record.summary) || undefined;
}
function mapEspnPlayer(p) {
  const headshot = p.headshot && (p.headshot.href || p.headshot);
  const position = p.position && (p.position.abbreviation || p.position.name || p.position.displayName || p.position);
  return {
    id: String(p.id || ''), name: String(p.displayName || p.fullName || p.name || ''),
    avatar: typeof headshot === 'string' ? headshot : undefined,
    position: position ? String(position) : undefined,
    number: p.jersey ? String(p.jersey) : undefined
  };
}
// ESPN public team roster endpoint returns {season, athletes:[athlete,...]} for
// pro leagues; some leagues group athletes as {position, items:[athlete,...]}.
function rosterAthletes(root) {
  const rows = [];
  function add(value) {
    if (!value) return;
    if (Array.isArray(value)) { value.forEach(add); return; }
    if (value.items && Array.isArray(value.items)) { add(value.items); return; }
    if (value.athlete) { add(value.athlete); return; }
    rows.push(value);
  }
  add(root && root.athletes);
  return rows.map(mapEspnPlayer).filter(p => p.id && p.name);
}
async function fetchEspnRoster(cfg, teamId) {
  const root = await extJson('https://site.api.espn.com/apis/site/v2/sports/' + cfg.path + '/teams/' + encodeURIComponent(teamId) + '/roster');
  return rosterAthletes(root);
}
function sportsLeagueKeyFromId(id) {
  const row = SPORTS_LEAGUES.find(x => x[0] === String(id || ''));
  return row ? row[1] : '';
}
async function resolveMatchTeam(cfg, name, existingId) {
  let id = existingId || '';
  if (!id && TEAM_EN[name]) id = await findEspnTeamId(cfg, name);
  if (!id) return null;
  let roster;
  try {
    roster = await fetchEspnRoster(cfg, id);
  } catch (_) {
    // Team ID is still valid if the optional roster endpoint is unavailable.
  }
  return { id: id, roster: roster };
}
async function enrichMatchTeams(match, leagueId, homeName, awayName) {
  const key = sportsLeagueKeyFromId(leagueId) || sportsLeagueIdFromName(match.leagueName);
  const cfg = ESPN_LEAGUE[key];
  if (!cfg) return { home: null, away: null };
  const currentHomeId = match.home && match.home.id;
  const currentAwayId = match.away && match.away.id;
  const resolved = await Promise.all([
    resolveMatchTeam(cfg, homeName, currentHomeId).catch(() => null),
    resolveMatchTeam(cfg, awayName, currentAwayId).catch(() => null),
  ]);
  return { home: resolved[0], away: resolved[1] };
}
async function sportsItems(leagueId) {
  const liveResult = await legacy.category({ id: 'L' + leagueId, page: 1 });
  let liveItems = liveResult.items || [];
  try { liveItems = await enrichItems(parseLiveList((await http(BASE + '/match/' + leagueId + '/live')).body)); }
  catch (_) { /* Preserve the source list if the optional ID-enrichment fetch fails. */ }
  const replay = await legacy.category({ id: 'R' + leagueId, page: 1 });
  const out = [];
  (liveItems || liveResult.items || []).forEach(x => {
    const id = sportsStableId('L', x && x.id);
    const match = sportsMatch(x, leagueId, [{ id: id, name: '直播', kind: 'live' }], 'L');
    if (match) out.push(match);
  });
  (replay.items || []).forEach(x => {
    const id = sportsStableId('R', x && x.id);
    const match = sportsMatch(x, leagueId, [{ id: id ? id + '|0' : '', name: '录像', kind: 'replay' }], 'R');
    if (match) out.push(match);
  });
  return out;
}
function normalizeStreams(result) {
  const seen = {};
  const streams = (result && Array.isArray(result.streams) ? result.streams : []).map((stream, index) => {
    const url = sportsUrl(stream && stream.url);
    if (!/^https?:\/\//i.test(url) || seen[url]) return null;
    seen[url] = 1;
    return {
      name: sportsText(stream && stream.name) || `线路${index + 1}`,
      url: url,
      format: sportsText(stream && stream.format) || 'hls',
      headers: stream && stream.headers && typeof stream.headers === 'object' ? stream.headers : undefined,
    };
  }).filter(Boolean);
  if (!streams.length) fail('E_NOT_FOUND', '当前线路没有可播放流');
  return streams;
}
export default {
  async leagues() {
    return {
      schemaVersion: SPORTS_SCHEMA_VERSION,
      capabilities: SPORTS_CAPABILITIES.slice(),
      matchesScope: 'league',
      refresh: {
        liveRefreshSec: SPORTS_REFRESH.liveRefreshSec,
        idleRefreshSec: SPORTS_REFRESH.idleRefreshSec,
        minIntervalSec: SPORTS_REFRESH.minIntervalSec,
      },
      leagues: SPORTS_LEAGUES.map(x => ({ id: x[0], name: x[1], tabs: ['matches'] })),
    };
  },
  async matches({ leagueId }) {
    if (leagueId) return { matches: await sportsItems(String(leagueId)) };
    const all = [];
    for (const x of SPORTS_LEAGUES) all.push(...await sportsItems(x[0]));
    return { matches: all };
  },
  async replays({ leagueId, page = 1 }) {
    const lid = String(leagueId || '1');
    if (!SPORTS_BY_NAME[lid] && !SPORTS_LEAGUES.some(x => x[0] === lid)) fail('E_PARSE', '联赛编号无效');
    const result = await legacy.category({ id: 'R' + lid, page: Math.max(1, Number(page) || 1) });
    const matches = (result.items || []).map(item => {
      const id = sportsStableId('R', item.id);
      return sportsMatch(item, lid, [{ id: id + '|0', name: '录像', kind: 'replay' }], 'R');
    }).filter(Boolean);
    return { matches: matches, page: result.page, hasMore: result.hasMore };
  },
  async match({ matchId, leagueId }) {
    const kind = sportsKind(matchId);
    const id = sportsStableId(kind, matchId);
    if (!id) fail('E_PARSE', '比赛编号无效');
    const d = await legacy.detail({ id: id });
    const resolvedLeagueId = sportsText(leagueId) || sportsLeagueIdFromName(d.author);
    const rawLines = [];
    (d.lines || []).forEach(group => (group.episodes || []).forEach(ep => {
      const eid = sportsText(ep && ep.id);
      if (eid) rawLines.push({ id: eid, name: sportsText(ep.name) || '线路', kind: kind === 'R' ? 'replay' : 'live' });
    }));
    const sides = sportsSides(d.title);
    const lines = sportsLines(kind, id, rawLines);
    const match = {
      id: id,
      leagueId: resolvedLeagueId || undefined,
      leagueName: sportsText(d.author) || undefined,
      title: sportsText(d.title) || `比赛 ${id}`,
      status: sportsStatus(d, kind),
      period: sportsText(d.desc) || undefined,
      cover: sportsUrl(d.cover) || undefined,
      hasLive: kind === 'L',
      hasReplay: kind === 'R',
      lines: lines,
    };
    if (sides.home) match.home = { name: sides.home };
    if (sides.away) match.away = { name: sides.away };
    // Real IDs/rosters only: map Chinese source names to ESPN and confirm each ID
    // with a successful team-detail response. This enables both live and replay
    // detail pages without fabricating team/player records.
    const roster = { home: [], away: [] };
    try {
      const teams = await enrichMatchTeams(match, resolvedLeagueId, sides.home, sides.away);
      if (teams.home) {
        match.home = Object.assign({}, match.home || { name: sides.home }, { id: teams.home.id });
        roster.home = teams.home.roster || [];
      }
      if (teams.away) {
        match.away = Object.assign({}, match.away || { name: sides.away }, { id: teams.away.id });
        roster.away = teams.away.roster || [];
      }
    } catch (_) { /* Optional ESPN lookup failure leaves names and playback available. */ }
    return { match: match, lines: lines, roster: roster };
  },
  async team({ teamId, leagueId }) {
    const cfg = ESPN_LEAGUE[SPORTS_LEAGUES.find(x => x[0] === String(leagueId || ''))?.[1]];
    if (!cfg) fail('E_PARSE', '联赛编号无效');
    let id = String(teamId || '').trim();
    if (!/^\d{1,12}$/.test(id)) {
      id = await findEspnTeamId(cfg, id);
      if (!id) fail('E_NOT_FOUND', 'ESPN 未找到球队');
    }
    const root = await extJson('https://site.api.espn.com/apis/site/v2/sports/' + cfg.path + '/teams/' + id + '?enable=roster');
    const team = root.team || (root.sports && root.sports[0] && root.sports[0].leagues && root.sports[0].leagues[0] && root.sports[0].leagues[0].teams && root.sports[0].leagues[0].teams[0] && root.sports[0].leagues[0].teams[0].team) || root;
    const rosterRows = (root.roster && (root.roster.athletes || root.roster.entries)) || team.athletes || [];
    const roster = rosterRows.map(row => mapEspnPlayer(row.athlete || row)).filter(p => p.id && p.name);
    let rank;
    try {
      const standings = await fetchStandings(SPORTS_LEAGUES.find(x => x[0] === String(leagueId))[1]);
      for (const group of (standings && standings.groups) || []) {
        const row = group.rows.find(x => x.team.id === id || TEAM_EN[x.team.name] === team.displayName);
        if (row && row.rank != null) { rank = row.rank; break; }
      }
    } catch (_) {}
    const model = { id: String(team.id || id), name: String(team.displayName || team.name || team.shortDisplayName || ''),
      shortName: team.abbreviation || team.shortDisplayName || undefined, logo: team.logo || undefined,
      record: espnRecord(team), rank: rank };
    if (!model.name) fail('E_PARSE', 'ESPN 球队资料缺少名称');
    return { team: model, roster: roster, desc: team.note || undefined, venue: team.venue && team.venue.fullName || undefined, coach: undefined, matches: [], news: [], blocks: [], followable: true };
  },
  async player({ playerId, teamId, leagueId }) {
    const league = SPORTS_LEAGUES.find(x => x[0] === String(leagueId || ''));
    if (!league || !/^\d{1,12}$/.test(String(playerId || ''))) fail('E_PARSE', '球员或联赛编号无效');
    const cfg = ESPN_LEAGUE[league[1]];
    const root = await extJson('https://site.api.espn.com/apis/site/v2/sports/' + cfg.path + '/athletes/' + playerId);
    const p = root.athlete || root;
    const player = mapEspnPlayer(p);
    if (!player.id || !player.name) fail('E_NOT_FOUND', 'ESPN 未找到球员');
    const stats = [];
    const summary = root.statistics || root.stats;
    const categories = (summary && summary.splits && summary.splits.categories) || summary && summary.categories || [];
    categories.forEach(c => (c.stats || []).forEach(s => {
      const label = s.shortDisplayName || s.name || s.abbreviation;
      const value = s.displayValue != null ? s.displayValue : s.value;
      if (label && value != null) stats.push({ label: String(label), value: String(value) });
    }));
    const athleteTeam = p.team || (p.teams && p.teams[0] && p.teams[0].team) || null;
    return { player: player, team: athleteTeam ? { id: String(athleteTeam.id || teamId || ''), name: String(athleteTeam.displayName || athleteTeam.name || ''), logo: athleteTeam.logo || undefined } : undefined,
      desc: [p.displayHeight, p.displayWeight, p.dateOfBirth].filter(Boolean).join(' · ') || undefined,
      stats: stats, career: [], blocks: [] };
  },
  async play({ id, matchId, lineId, episodeId }) {
    const kind = sportsKind(id || matchId);
    const matchKey = sportsStableId(kind, id || matchId);
    const lineKey = sportsText(lineId || episodeId);
    if (!matchKey || !lineKey) fail('E_NOT_FOUND', '比赛或线路引用无效');
    if (kind === 'R' && lineKey.indexOf(matchKey + '|') !== 0) fail('E_NOT_FOUND', '线路不属于当前录像');
    if (kind === 'L' && lineKey !== matchKey) fail('E_NOT_FOUND', '线路不属于当前直播');
    const result = await legacy.play({ id: matchKey, episodeId: lineKey });
    return Object.assign({}, result, { streams: normalizeStreams(result) });
  }
};

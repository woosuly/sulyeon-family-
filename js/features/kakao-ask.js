// ═══════════════════════════════════════════════════════════
// 💬 카톡·문자 "읽어드릴까요?" 팝업 (안드로이드 앱, 받는 카톡방 + 연락처에 저장된 사람의 문자)
//   설연이 열려 있을 때 카톡이 오면: 팝업 + "카톡이 왔습니다. 읽어드릴까요?" 묻고 5초 듣기
//     "네·응·읽어" → 읽어 줌 / "아니·됐어" → 닫기 / 버튼으로도 가능
//   설연이 닫혀 있으면: 안드로이드 팝업 알림의 [읽어주기] 버튼 (KakaoAsk.java)
//   기본: 블루투스(차·이어폰) 연결됐을 때만. 앱 밖이면 블루투스로 "○○님 카톡이 왔습니다. 읽어드릴까요?"까지 들려 줌
//   설정 → 문자·카톡에서 끄기·조건 변경
// ═══════════════════════════════════════════════════════════
const kkN = () => window.Capacitor && Capacitor.Plugins && Capacitor.Plugins.SeolyeonNative;
let kkRec = null;
function kkPopup(room, from, text, n) {
    let m = document.getElementById('kk-pop');
    if (!m) { m = document.createElement('div'); m.id = 'kk-pop'; m.className = 'kk-pop'; document.body.appendChild(m); }
    const same = m.dataset.room === room && m.style.display === 'flex';
    m.dataset.room = room; m.style.display = 'flex';
    const sms = room.startsWith('문자 · '), what = sms ? '문자' : '카톡'; m.dataset.what = what;
    m.innerHTML = `<div class="kk-card${sms ? ' sms' : ''}"><div class="kk-h">${sms ? '✉️' : '💬'} <b>${famEsc(room)}</b>${n > 1 ? ` <em>${n}개</em>` : ''}</div>
        <div class="kk-t">${room === from || sms ? '' : famEsc(from) + ': '}${famEsc(String(text).slice(0, 80))}${String(text).length > 80 ? '…' : ''}</div>
        <div class="kk-q">${what}가 왔습니다. 읽어드릴까요? <span id="kk-mic" class="kk-mic"></span></div>
        <div class="kk-list" id="kk-list" style="display:none"></div>
        <div class="kk-b"><button class="fam-btn" onclick="kkNo()">괜찮아요</button><button class="fam-btn" onclick="kkView()">보기</button><button class="fam-btn" onclick="kkOpenApp()">${sms ? '문자' : '카톡'} 열기</button><button class="fam-btn pri" onclick="kkYes()">읽어주기</button></div></div>`;
    clearTimeout(kkPopup._t); kkPopup._t = setTimeout(() => kkHide(), 30000);
    if (!same) kkAskVoice();
}
// 보기: 쌓인 메시지 전부 펼침 (팝업은 닫히지 않게 시간 연장, 묻는 소리·듣기는 멈춤)
async function kkView() {
    const m = document.getElementById('kk-pop'), room = m && m.dataset.room, el = document.getElementById('kk-list'), N = kkN(); if (!room || !el) return;
    try { kkRec && kkRec.abort(); } catch (e) {} try { window.speechSynthesis && speechSynthesis.cancel(); } catch (e) {}
    const r = N && N.kakaoAsk ? await N.kakaoAsk({ room }).catch(() => ({})) : {}, list = r.list || [];
    const sms = room.startsWith('문자 · ');
    el.innerHTML = list.length ? list.map(x => `<div>${x.from && x.from !== room && !sms ? `<b>${famEsc(x.from)}</b> ` : ''}${famEsc(x.text)}</div>`).join('') : '<div style="color:#94a3b8">이미 읽었거나 지운 메시지입니다.</div>';
    el.style.display = 'block'; m.querySelector('.kk-t').style.display = 'none';
    clearTimeout(kkPopup._t); kkPopup._t = setTimeout(() => kkHide(), 120000);
}
// 원래 앱(카톡·문자)으로 가서 보기·답장
function kkOpenApp() {
    const m = document.getElementById('kk-pop'), sms = m && m.dataset.room && m.dataset.room.startsWith('문자 · '), N = kkN(); kkNo();
    if (N && N.openApp) N.openApp({ pkg: sms ? 'com.samsung.android.messaging' : 'com.kakao.talk' }).catch(() => {});
}
function kkHide() { const m = document.getElementById('kk-pop'); if (m) m.style.display = 'none'; try { kkRec && kkRec.abort(); } catch (e) {} kkRec = null; }
function kkYes() { const m = document.getElementById('kk-pop'), room = m && m.dataset.room; kkHide(); const N = kkN(); if (room && N && N.kakaoRead) N.kakaoRead({ room }); }
function kkNo() { const m = document.getElementById('kk-pop'), room = m && m.dataset.room; kkHide(); const N = kkN(); if (room && N && N.kakaoClear) N.kakaoClear({ room }); }
// 소리로 묻고 대답 듣기 (다른 걸 읽어 주는 중이거나 마이크 사용 중이면 버튼만)
function kkAskVoice() {
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition, ss = window.speechSynthesis;
    if (!SR || !ss || ss.speaking || (typeof famRec !== 'undefined' && famRec)) return;
    const u = new SpeechSynthesisUtterance((document.getElementById('kk-pop')?.dataset.what || '카톡') + '가 왔습니다. 읽어드릴까요?'); u.lang = 'ko-KR';
    u.onend = () => {
        if (document.getElementById('kk-pop')?.style.display !== 'flex') return;
        const r = new SR(); kkRec = r; r.lang = 'ko-KR'; r.interimResults = false;
        const mic = document.getElementById('kk-mic'); if (mic) mic.textContent = '🎤 듣는 중';
        let said = '';
        r.onresult = e => { said = e.results[0][0].transcript || ''; };
        r.onend = () => {
            kkRec = null; const mc = document.getElementById('kk-mic'); if (mc) mc.textContent = '';
            if (/(네|예|응|어|읽어|그래|좋아|부탁)/.test(said) && !/(아니|싫|됐어|괜찮|나중)/.test(said)) kkYes();
            else if (/(아니|싫|됐어|괜찮|나중|그만)/.test(said)) kkNo();
        };
        r.onerror = () => {};
        try { r.start(); setTimeout(() => { try { r.stop(); } catch (e) {} }, 6000); } catch (e) { kkRec = null; }
    };
    ss.speak(u);
}
// 설정 → 문자·카톡
function kkSetHtml() {
    const N = kkN(); if (!N || !N.kakaoAsk) return '';
    setTimeout(() => N.kakaoAsk({}).then(r => { const c = document.getElementById('kk-on'), b = document.getElementById('kk-bt'); if (c) c.checked = !!r.on; if (b) b.checked = r.btOnly !== false; }).catch(() => {}), 50);
    return `<label class="fs-tog"><div><b>"읽어드릴까요?" 묻기</b><small>받는 카톡방 · 연락처에 있는 사람의 문자</small></div><input type="checkbox" id="kk-on" onchange="kkN().kakaoAsk({on:this.checked});famToast(this.checked?'읽어드릴지 묻습니다':'묻지 않습니다')"></label>
        <label class="fs-tog sub"><div><b>차·이어폰(블루투스) 연결됐을 때만</b></div><input type="checkbox" id="kk-bt" onchange="kkN().kakaoAsk({btOnly:this.checked})"></label>${nrSetHtml()}`;
}
// 뉴스 브리핑 자동 공유: 카톡으로 매일 오는 '주요신문 헤드라인'에 기흥·천안·청주 날씨를 붙여 지정 방으로 (NewsRelay.java)
function nrSetHtml() {
    const N = kkN(); if (!N || !N.newsRelay) return '';
    setTimeout(nrLoad, 60);
    return `<label class="fs-tog"><div><b>뉴스 브리핑 자동 공유</b><small>평일 아침 8시(공휴일 제외) 투자 참고 요약(정책·국내 경제 위주)+기흥·천안·청주 날씨를 보냄 · 재료는 아침에 받은 '주요신문 헤드라인', 없으면 경제 뉴스</small></div><input type="checkbox" id="nr-on" onchange="nrSave({on:this.checked})"></label>
        <div class="fs-row sub"><div><b>보낼 방</b><small id="nr-log">불러오는 중…</small></div><input id="nr-room" class="fam-in" style="max-width:140px" onchange="nrSave({room:this.value})"></div>
        <div class="fs-row sub" id="nr-rooms" style="flex-wrap:wrap;gap:4px"></div>
        <div class="fs-row sub"><div><small>그 방 답장 칸이 살아 있으면 자동 전송 · 없으면 '브리핑 준비됨' 알림 → 누르면 카톡이 열리고 방만 골라 전송 (그 뒤 21시 전 그 방에 카톡이 오면 자동 전송)</small></div><button class="fam-btn" onclick="nrMake()">지금 만들어 보내기</button></div>
        <div class="fs-row sub"><div><small>마지막으로 만든 브리핑 전체(카톡에 간 것과 비교용)</small></div><button class="fam-btn" onclick="nrView()">브리핑 보기</button></div>
        <div class="fs-row sub"><textarea id="nr-paste" class="fam-in" rows="2" placeholder="시험: 뉴스 글을 붙여 넣고 →" style="flex:1"></textarea><button class="fam-btn pri" onclick="nrPaste()">붙여 보내기</button></div>
        <div class="fs-row sub"><div><small>그 방에 새 카톡이 없어 못 보낼 때: 날씨 붙여 줄인 글로 카톡 공유창을 열어 방만 고르면 됨</small></div><button class="fam-btn" onclick="nrShare()">카톡으로 직접 공유</button></div>`;
}
function nrShow(r) {
    const on = document.getElementById('nr-on'), rm = document.getElementById('nr-room'), lg = document.getElementById('nr-log');
    if (on) on.checked = !!r.on; if (rm && document.activeElement !== rm) rm.value = r.room || '';
    if (lg) lg.textContent = (r.log || '아직 받은 브리핑 없음') + (r.pend ? ' · 보낼 것 대기 중' : '');
}
function nrLoad() {
    const N = kkN(); if (!N || !N.newsRelay) return;
    N.newsRelay({}).then(nrShow).catch(() => {});
    // 지금 답장 칸이 살아 있는 카톡방 (여기 보이는 방이어야 바로 보낼 수 있음) — 누르면 보낼 방으로
    if (N.replyTargets) N.replyTargets().then(r => {
        const el = document.getElementById('nr-rooms'); if (!el) return;
        const rooms = (r.items || []).filter(t => /kakao/.test(t.pkg)).map(t => t.room);
        el.innerHTML = rooms.length ? '<small style="width:100%">지금 보낼 수 있는 카톡방:</small>' + rooms.slice(0, 12).map(x => `<button class="fam-btn" style="padding:3px 8px;font-size:12px" onclick="nrSave({room:${famEsc(JSON.stringify(x))}})">${famEsc(x)}</button>`).join('')
            : '<small>지금 보낼 수 있는 카톡방이 없음 (설연 설치·업데이트 뒤 카톡이 온 방만 보임)</small>';
    }).catch(() => {});
}
// 앱(NewsRelay.java)과 같은 규칙: 기사마다 제목+첫 설명 → 그래도 길면 제목만 → 그래도 길면 뒤를 자름
function nrTrim(t, keep) {
    const o = [];
    for (let l of String(t).split('\n')) {
        l = l.trim(); if (!l) continue;
        if (l.startsWith('《') && o.length) o.push('');
        if (l.startsWith('☞')) { const seg = l.split('...'); l = seg[0].trim() + seg.slice(1, keep + 1).map(x => '...' + x.trim()).join(''); }
        o.push(l);
    }
    return o.join('\n').trim();
}
function nrShorten(t, max) {
    if (t.length <= max) return t;
    const a = nrTrim(t, 1); if (a.length <= max) return a;
    const b = nrTrim(t, 0); if (b.length <= max) return b;
    const cut = b.lastIndexOf('\n', max - 2); return b.slice(0, cut > 0 ? cut : max - 2) + '\n…';
}
const NR_DESC = c => c <= 0 ? '맑음' : c <= 2 ? '구름 조금' : c === 3 ? '흐림' : c <= 48 ? '안개' : c <= 67 ? '비' : c <= 77 ? '눈' : c <= 82 ? '소나기' : c <= 86 ? '눈' : '뇌우';
const NR_ICON = c => c <= 0 ? '☀️' : c <= 2 ? '🌤' : c === 3 ? '☁️' : c <= 48 ? '🌫' : c <= 67 ? '🌧' : c <= 77 ? '❄️' : c <= 82 ? '🌦' : c <= 86 ? '❄️' : '⛈';
// 기흥·천안·청주 날씨 (앱 NewsRelay.weather와 같은 모양)
const NR_CITY = [['기흥', 37.2753, 127.1159], ['천안', 36.8151, 127.1139], ['청주', 36.6424, 127.489]];
async function nrWeather() {
    const d = new Date(), day = `${d.getMonth() + 1}/${d.getDate()}(${'일월화수목금토'[d.getDay()]})`;
    const rows = await Promise.all(NR_CITY.map(async ([n, la, lo]) => {
        try {
            const j = await (await fetch(`https://api.open-meteo.com/v1/forecast?latitude=${la}&longitude=${lo}&current=temperature_2m&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&forecast_days=1&timezone=Asia%2FSeoul`)).json();
            const c = j.daily.weather_code[0], pop = j.daily.precipitation_probability_max[0];
            return `${NR_ICON(c)} ${n} ${NR_DESC(c)} · 지금 ${Math.round(j.current.temperature_2m)}° · ${Math.round(j.daily.temperature_2m_min[0])}° / ${Math.round(j.daily.temperature_2m_max[0])}°` + (pop >= 20 ? ` · 비·눈 ${pop}%` : '');
        } catch (e) { return null; }
    }));
    const ok = rows.filter(Boolean);
    return ok.length ? `🌤 ${day} 날씨\n` + ok.join('\n') : `🌤 ${day} 날씨는 지금 불러오지 못했습니다`;
}
const NR_PROMPT = `아래는 오늘 아침 뉴스 재료다. 투자 참고용 아침 브리핑으로 정리하라.
- 정책(정부·한은·금융당국·세제·규제)과 국내 경제·금융시장·산업/기업·부동산 위주. 사회면 사건·사고·정치 공방은 뺀다. 해외는 국내 시장·업종에 영향 있는 것만.
- 기사 수는 줄이고 내용을 담는다: 가장 중요한 5~7개만 골라, 각 2~3줄로 '무슨 일인지(재료에 나온 수치·주체 포함) → 시장·업종에 주는 의미'를 쓴다.
- 형식(카카오톡용 평문, 마크다운·굵게·링크 금지):
📊 투자 참고 브리핑

1) 제목 한 줄
   내용 2~3줄

2) …

오늘 볼 것: 재료에 나온 발표·일정만 1~3개
- 재료에 없는 수치·사실·전망을 지어내지 말 것. 매수·매도 권유 표현 금지.
- 전체 1,500자 이내.`;
function nrEcon(t) {
    const o = []; let keep = true, any = false;
    for (const line of String(t).split('\n')) { const l = line.trim(); if (l.startsWith('《')) { keep = /(경제|금융|기업|부동산|정책|산업|증권|재테크)/.test(l.replace(/[\s《》]/g, '')); any = any || keep; } if (keep) o.push(line); }
    return any ? o.join('\n').trim() : t;
}
async function nrCompose(t) {
    let sum = '';
    try { if (typeof famCallAI === 'function') sum = ((await famCallAI(NR_PROMPT, t, { maxTokens: 2000 })).text || '').replace(/\*\*/g, '').trim(); } catch (e) {}
    if (sum.length < 80) sum = nrShorten(nrEcon(t), 3000 - 120); else if (sum.length > 2880) sum = nrShorten(sum, 2880);
    return (await nrWeather()) + '\n\n' + sum;
}
async function nrShare() {
    const el = document.getElementById('nr-paste'); let t = (el && el.value || '').trim();
    if (!t) { try { t = (await navigator.clipboard.readText() || '').trim(); } catch (e) {} }
    if (t.length < 100) { famToast('뉴스 글을 복사하거나 칸에 붙여 넣어 주세요'); return; }
    famToast('투자 참고용으로 요약하는 중…');
    famShare(await nrCompose(t));
}
async function nrPaste() {
    const el = document.getElementById('nr-paste'); let t = (el && el.value || '').trim();
    if (!t) { try { t = (await navigator.clipboard.readText() || '').trim(); } catch (e) {} }
    if (t.length < 100) { famToast('뉴스 글을 붙여 넣어 주세요'); return; }
    famToast('요약해서 보내는 중… (최대 1분)'); const ai = nrAiCfg(); await nrSave(ai ? { text: t, ai } : { text: t }); if (el) el.value = '';
}
async function nrView() {
    const N = kkN(); if (!N || !N.newsRelay) return;
    const r = await N.newsRelay({}).catch(() => ({})), t = r.lastMsg || '';
    if (!t) { famToast('아직 만든 브리핑이 없습니다'); return; }
    famSheet(`<b>📊 마지막 브리핑 · ${t.length}자</b><pre style="white-space:pre-wrap;font:13px/1.5 inherit;margin:8px 0 0">${famEsc(t)}</pre><button class="fam-btn" style="margin-top:8px" onclick="famShare(${famEsc(JSON.stringify(t))})">카톡으로 공유</button>`);
}
async function nrMake() {
    famToast('뉴스 모아 요약하는 중… (최대 1분)'); const ai = nrAiCfg(); await nrSave(ai ? { make: true, ai } : { make: true });
}
async function nrSave(o) {
    const N = kkN(); if (!N || !N.newsRelay) return;
    try { const r = await N.newsRelay(o); nrShow(r); if (o.text || o.make) famToast(r.pend ? '답장 칸이 없어 알림으로 띄웠습니다 — 알림을 눌러 보내세요' : r.room + '에 보냈습니다'); else if (o.send) famToast(r.pend ? '아직 못 보냄 · 기록 확인' : (r.log || '보낼 브리핑이 없습니다')); else if ('on' in o) famToast(o.on ? '뉴스 브리핑을 ' + r.room + '에 공유합니다' : '자동 공유를 껐습니다'); }
    catch (e) { famToast('설정 실패: ' + e.message); }
}
(function () {
    const wait = () => { const N = kkN(); if (N && N.addListener) { try { N.addListener('kakaoIn', d => kkPopup(d.room, d.from, d.text, d.n)); } catch (e) {} } };
    window.addEventListener('load', () => setTimeout(wait, 800));
})();

// 한미연 폰: 카톡·문자가 원래 알림과 설연 팝업으로 두 번 오는 게 불편 → 처음 한 번 '읽어드릴까요?'와 카톡 받을 방을 꺼 둠 (설정 → 문자·카톡에서 다시 켤 수 있음)
function kkWifeOff() {
    const N = kkN(); if (!N || !N.kakaoAsk || typeof famUser !== 'function' || famUser() !== '한미연') return false;
    try { if (localStorage.getItem('kkWifeOff1')) return false; } catch (e) { return false; }
    N.kakaoAsk({ on: false }).catch(() => {});
    if (N.setKakaoRooms) N.setKakaoRooms({ rooms: [] }).catch(() => {});
    try { localStorage.setItem('kkWifeOff1', '1'); } catch (e) {}
    return true;
}
// 정우설 폰: 처음 한 번 뉴스 브리핑 자동 공유를 'SDI 전우회'로 켜 둠
function nrFirstOn() {
    const N = kkN(); if (!N || !N.newsRelay || typeof famUser !== 'function' || famUser() !== '정우설') return false;
    try { if (localStorage.getItem('nrOn1')) return false; localStorage.setItem('nrOn1', '1'); } catch (e) { return false; }
    N.newsRelay({ on: true, room: 'SDI 전우회' }).catch(() => {});
    return true;
}
// 앞으로 1년 공휴일(대체·임시·선거일 포함)을 폰에 넘겨 둠 → 그날은 뉴스 브리핑을 보내지 않음
function nrHoliList() {
    if (typeof famHoli !== 'function' || typeof famDs !== 'function') return '';
    const out = [], d = new Date(); d.setHours(12, 0, 0, 0);
    for (let i = 0; i < 400; i++, d.setDate(d.getDate() + 1)) { const ds = famDs(d); if (famHoli(ds)) out.push(ds); }
    return out.join(',');
}
function nrAiCfg() {
    try { const p = famProv(), key = (famKeys()[p] || '').trim(); return key ? { p, key, model: famModel(p) } : null; } catch (e) { return null; }
}
// 키가 있는 AI 전부 (지금 쓰는 것 먼저) — 아침 요약이 한 곳에서 실패해도 다른 곳으로
function nrAiAll() {
    try {
        const k = famKeys(), cur = famProv(), ps = [cur, ...['claude', 'gpt', 'gemini'].filter(p => p !== cur)];
        return ps.filter(p => (k[p] || '').trim()).map(p => ({ p, key: k[p].trim(), model: famModel(p) }));
    } catch (e) { return []; }
}
function nrHoliSync() {
    const N = kkN(); if (!N || !N.newsRelay) return;
    const o = {}, h = nrHoliList(), ai = nrAiCfg(), ais = nrAiAll(); if (h) o.holi = h; if (ai) o.ai = ai; if (ais.length) o.ais = ais;
    if (Object.keys(o).length) N.newsRelay(o).catch(() => {});
}
(() => { const wait = () => { if (window.firebase && firebase.auth) firebase.auth().onAuthStateChanged(u => { if (u) setTimeout(() => { kkWifeOff(); nrFirstOn(); setTimeout(nrHoliSync, 3000); }, 2000); }); else setTimeout(wait, 1000); }; wait(); })();

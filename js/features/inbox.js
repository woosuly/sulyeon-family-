// ═══════════════════════════════════════════════════════════
// 📥 문자 비서 — 폰 문자를 읽어 확인 대기로 올림
//   카드 결제·취소 문자 → (지정 카드만) 가계부 반영 대기
//   그 밖의 문자(택배·예약·병원·고지서 등) → AI가 요약·일정·답장 초안 제안
//   반영은 항상 확인을 누른 뒤에만. 인증번호 문자는 폰에서부터 제외됨.
//   데이터: inbox/{id} { kind:'card'|'sms', owner, status:'pending'|'done'|'skip', ... }
// ═══════════════════════════════════════════════════════════
const IB_CARD_DEFAULT = { '1089': '정우설' };
let ibCards = (() => { try { return JSON.parse(localStorage.getItem('ibCards')) || IB_CARD_DEFAULT; } catch (e) { return IB_CARD_DEFAULT; } })();
let ibItems = [], ibUnsub = null, ibBusy = false;

const ibN = () => (typeof famPlug === 'function' ? famPlug('SeolyeonNative') : null);
const ibNorm = t => String(t || '').replace(/\[\s*web\s*발신\s*\]/gi, '').replace(/\s+/g, ' ').trim();
function ibHash(s) { let h = 5381; for (let i = 0; i < s.length; i++) h = ((h << 5) + h + s.charCodeAt(i)) | 0; return (h >>> 0).toString(36) + s.length.toString(36); }
const ibLS = (k, v) => { try { if (v === undefined) return JSON.parse(localStorage.getItem(k)); localStorage.setItem(k, JSON.stringify(v)); } catch (e) { return null; } };

// ── 카드 문자 해석 (삼성카드 형식) ─────────────────────────
//  승인: "삼성1089승인 정*설 7,000원 일시불 11/13 07:09 지에스차지비 누적2,239,771원"
//  취소: "[삼성카드]1089취소 11/11 주식회사차지비 -4,109원 q.samsungcard.com/…"
function ibParseCard(text, ts) {
    const t = ibNorm(text);
    let m, r = null;
    // "[삼성카드]취소 12/11거래 2건 대한항공(주) -1,456,400원 일시불" — 카드번호 없음, 날짜는 원래 거래일 → 가계부엔 받은 날로
    if ((m = t.match(/삼성(?:카드)?\]?\s*(\d{4})?\s*(?:승인)?\s*취소\s*(\d{1,2})\/(\d{1,2})\s*거래\s*(?:(\d+)\s*건)?\s*(.+?)\s+-?\s*([\d,]+)\s*원/))) {
        const now = new Date(ts || Date.now());
        r = { card: m[1] || ibOnlyCard(), cancel: true, amt: +m[6].replace(/,/g, ''), mo: now.getMonth() + 1, d: now.getDate(), hm: '', merchant: m[5].trim(), origMo: +m[2], origD: +m[3], cnt: +(m[4] || 1) };
    }
    // "[삼성카드]1089 자동결제 12/21접수 SK통신료(431324) 98,950원"
    else if ((m = t.match(/삼성(?:카드)?\]?\s*(\d{4})\s*자동\s*결제\s*(\d{1,2})\/(\d{1,2})\s*접수\s+(.+?)\s+([\d,]+)\s*원/)))
        r = { card: m[1], cancel: false, amt: +m[5].replace(/,/g, ''), mo: +m[2], d: +m[3], hm: '', merchant: m[4].replace(/\(\d+\)\s*$/, '').trim(), auto: true };
    else if ((m = t.match(/삼성(?:카드)?\s*(\d{4})\s*승인\s*(?:\S+\s+)?([\d,]+)\s*원\s*(?:일시불|\d+\s*개월|할부\S*)?\s*(\d{1,2})\/(\d{1,2})\s+(\d{1,2}:\d{2})\s+(.+?)(?:\s*누적\s*[\d,]+\s*원.*)?$/)))
        r = { card: m[1], cancel: false, amt: +m[2].replace(/,/g, ''), mo: +m[3], d: +m[4], hm: m[5], merchant: m[6].trim() };
    else if ((m = t.match(/삼성(?:카드)?\]?\s*(\d{4})\s*취소\s*(\d{1,2})\/(\d{1,2})\s+(.+?)\s+-?\s*([\d,]+)\s*원/)))
        r = { card: m[1], cancel: true, amt: +m[5].replace(/,/g, ''), mo: +m[2], d: +m[3], hm: '', merchant: m[4].trim() };
    else if ((m = t.match(/삼성(?:카드)?\]?\s*(\d{4})\s*(?:승인)?\s*취소\s*(?:\S+\s+)?-?\s*([\d,]+)\s*원\s*(?:일시불|\d+\s*개월|할부\S*)?\s*(\d{1,2})\/(\d{1,2})\s+(\d{1,2}:\d{2})\s+(.+?)(?:\s*누적\s*-?[\d,]+\s*원.*)?$/)))
        r = { card: m[1], cancel: true, amt: +m[2].replace(/,/g, ''), mo: +m[3], d: +m[4], hm: m[5], merchant: m[6].trim() };   // "삼성1089취소 정*설 4,109원 일시불 11/13 07:09 가맹점"
    else r = ibParseCardLoose(t);
    if (!r || !r.amt) return null;
    const base = new Date(ts || Date.now());
    let y = base.getFullYear(); if (r.mo > base.getMonth() + 1) y--;   // 1월에 받은 12월 결제 등
    r.date = `${y}-${String(r.mo).padStart(2, '0')}-${String(r.d).padStart(2, '0')}`;
    if (r.origMo) { let oy = base.getFullYear(); if (r.origMo > base.getMonth() + 1) oy--; r.origDate = `${oy}-${String(r.origMo).padStart(2, '0')}-${String(r.origD).padStart(2, '0')}`; }
    r.key = 'c_' + ibHash([r.card, r.cancel ? 'x' : 'o', r.date, r.hm, r.amt, r.merchant.replace(/\s/g, '')].join('|'));
    return r;
}
// 카드번호가 안 찍힌 문자(삼성카드 거래 취소 안내): 지정 카드가 하나면 그 카드로
function ibOnlyCard() { const k = Object.keys(ibCards); return k.length === 1 ? k[0] : ''; }
const ibLooksCard = t => t.length < 600 && /(카드|삼성)/.test(t) && /(취소\s*\d{1,2}\/\d{1,2}\s*거래|\d{4}\s*자동\s*결제|\d{4}\s*(승인|취소)[\s\S]*?[\d,]+\s*원|(승인|취소)[\s\S]*?\d{4}[\s\S]*?[\d,]+\s*원)/.test(t);
// 형식이 조금 다른 카드사 문자 예비 해석: 카드 4자리+승인/취소, 금액, 월/일은 꼭 있어야 함
function ibParseCardLoose(t) {
    if (!/(카드|삼성)/.test(t)) return null;
    const k = t.match(/(\d{4})\s*(?:\]\s*)?(승인\s*취소|취소|승인)/); if (!k) return null;
    const rest = t.replace(/누적\s*-?[\d,]+\s*원/g, ' ').replace(/(https?:\/\/)?\S+\.(com|kr|net)\S*/g, ' ');
    const a = rest.match(/-?\s*([\d,]{1,12})\s*원/), d = rest.match(/(\d{1,2})\/(\d{1,2})/), hm = rest.match(/\b(\d{1,2}:\d{2})\b/);
    if (!a || !d) return null;
    const merchant = rest.replace(/\[[^\]]*\]/g, ' ').replace(k[0], ' ').replace(a[0], ' ').replace(d[0], ' ').replace(hm ? hm[0] : '\u0000', ' ')
        .replace(/삼성(카드)?|일시불|\d+\s*개월|할부\S*|\S\*\S+|님/g, ' ').replace(/\s+/g, ' ').trim();
    if (!merchant) return null;
    return { card: k[1], cancel: /취소/.test(k[2]), amt: +a[1].replace(/,/g, ''), mo: +d[1], d: +d[2], hm: hm ? hm[1] : '', merchant };
}
// 취소 문자의 원 결제 찾기: 같은 금액의 카드 지출(아직 취소 안 된 것) 중 가맹점 이름이 비슷하고 날짜가 가까운 것
const ibMerch = s => String(s || '').replace(/\(취소\).*$/, '').split(' · ')[0].replace(/주식회사|\(주\)|㈜|\s/g, '').toLowerCase();
function ibCancelPair(c) {
    if (!c || !(c.amt < 0) || typeof anaAll !== 'function') return null;
    const amt = -c.amt, cm = ibMerch(c.merchant), dt = new Date(c.date).getTime();
    const sim = m => { m = ibMerch(m); if (!m || !cm) return false; if (m.includes(cm) || cm.includes(m)) return true; for (let i = 0; i + 3 <= cm.length; i++) if (m.includes(cm.slice(i, i + 3))) return true; return false; };
    if (c.origDate) {   // 원래 거래일이 찍힌 취소: 그날 같은 가맹점 결제(여러 건이면 합계가 맞는 묶음)
        const day = anaAll().filter(e => e.type === '지출' && e.amt > 0 && !e.canceledBy && !e.cancelOf && e.date === c.origDate && sim(e.memo));
        const one = day.find(e => e.amt === amt); if (one) return one;
        for (let i = 0; i < day.length; i++) for (let j = i + 1; j < day.length; j++) if (day[i].amt + day[j].amt === amt) return [day[i], day[j]];
        if (day.length && day.reduce((a, e) => a + e.amt, 0) === amt) return day;
    }
    const cand = anaAll().filter(e => e.type === '지출' && e.amt === amt && !e.canceledBy && !e.cancelOf && e.date <= c.date && dt - new Date(e.date).getTime() <= 120 * 864e5);
    const near = (a, b) => (dt - new Date(a.date).getTime()) - (dt - new Date(b.date).getTime());
    const good = cand.filter(e => sim(e.memo)).sort(near);
    if (good.length) return good[0];
    const close = cand.filter(e => e.src === 'card' && dt - new Date(e.date).getTime() <= 14 * 864e5);
    return close.length === 1 ? close[0] : null;   // 이름이 달라도 2주 안 같은 금액 카드 결제가 하나뿐이면 그것
}
// 홈 입력창에 카드 문자를 붙여 넣으면: 문자로 받은 것과 똑같이 가계부 확인 대기로 (RCS라 자동으로 못 받은 문자 등)
async function ibCardFromText(raw) {
    const c = ibParseCard(raw); if (!c) return false;
    const ref = db.collection('inbox').doc(c.key), old = await ref.get().catch(() => null);
    if (old && old.exists && old.data().status !== 'pending') { famFeedAdd(`이 카드 문자는 이미 ${old.data().status === 'done' ? '가계부에 반영' : '처리'}했습니다. (${ibMD(c.date)} ${famEsc(c.merchant)} ${c.cancel ? '-' : ''}${c.amt.toLocaleString('ko-KR')}원)`); return true; }
    await ref.set({ id: c.key, kind: 'card', owner: famUser() || '정우설', status: 'pending', at: Date.now(), ts: Date.now(),
        card: c.card, member: ibCards[c.card] || famUser() || '정우설', date: c.date, amt: c.cancel ? -c.amt : c.amt, cancel: c.cancel,
        merchant: c.merchant, category: ibCardCat(c.merchant), raw: ibNorm(raw), hm: c.hm || '', warn: c.cancel ? '' : ibCardWarn(c, [c]) , ...(c.origDate ? { origDate: c.origDate, cnt: c.cnt || 1 } : {})});
    famFeedAdd(`💳 카드 문자를 읽었습니다: <b>${ibMD(c.date)} ${famEsc(c.merchant)} ${c.cancel ? '취소 -' : ''}${c.amt.toLocaleString('ko-KR')}원</b>. 확인 대기에서 반영해 주세요.`);
    setTimeout(() => typeof ibOpen === 'function' && ibOpen(), 300);
    return true;
}
// 이상 결제: 새벽 결제, 같은 가맹점·금액이 10분 안에 두 번, 평소보다 훨씬 큰 금액
function ibCardWarn(c, batch) {
    const w = [], h = c.hm ? +c.hm.split(':')[0] : -1;
    if (h >= 0 && h < 5) w.push('새벽 결제');
    const toMin = x => x.hm ? +x.hm.split(':')[0] * 60 + +x.hm.split(':')[1] : -999;
    if (batch.some(o => o !== c && !o.cancel && o.date === c.date && o.amt === c.amt && o.merchant === c.merchant && Math.abs(toMin(o) - toMin(c)) <= 10)) w.push('같은 결제 두 번');
    try {
        const past = (typeof anaAll === 'function' ? anaAll() : []).filter(e => e.type === '지출' && e.amt > 0).map(e => e.amt).sort((a, b) => a - b);
        const med = past.length >= 10 ? past[Math.floor(past.length / 2)] : 0;
        if (med && c.amt >= Math.max(med * 8, 300000)) w.push('평소보다 큰 금액');
    } catch (e) {}
    return w.join(' · ');
}
function ibCardCat(merchant) {
    const h = typeof famHistCat === 'function' ? famHistCat(merchant, '지출') : '';
    if (h) return h;
    if (/차지비|충전|주유|오일|에너지|하이패스|주차|택시|코레일|SRT/i.test(merchant)) return '교통비';
    if (/샷|와인|주류|카페|커피|식당|푸드|치킨|피자|베이커리|배달/i.test(merchant)) return '식사';
    if (/마트|이마트|홈플러스|롯데마트|코스트코|다이소|편의점|GS25|CU|세븐/i.test(merchant)) return '생활비';
    return typeof famGuessCat === 'function' ? famGuessCat(merchant, '지출') : '기타지출';
}

// ── 폰에서 문자 가져와 정리 ──────────────────────────────
// 받은 메시지 원문 기록 (30일): "와이프한테 일주일 동안 온 카톡 정리해 줘" 같은 질문에 답하려고
//   AI가 '할 일 없음'으로 넘긴 대화도 남김. 받는 사람 본인 화면·질문에만 씀. 인증번호류는 남기지 않음
//   msgLog/{key} {owner, ts, kind(kakao|sms|app), app, room, from, text}
async function ibLogSave(list, me) {
    const SECRET = /인증\s*번호|인증\s*코드|verification|OTP|验证码|校验码|비밀번호|password/i;
    const L = list.filter(x => x.raw && !SECRET.test(x.raw)); if (!L.length) return;
    try {
        const b = db.batch();
        L.forEach(x => b.set(db.collection('msgLog').doc(x.key), { owner: me, ts: x.ts || Date.now(), kind: x.kind, app: x.kind === 'kakao' ? '카톡' : x.kind === 'app' ? (x.app || '메신저') : '문자', room: x.room || '', from: x.name || x.from || '', text: x.raw.slice(0, 1500) }));
        await b.commit();
    } catch (e) {}
    // 하루 한 번 30일 지난 내 기록 지우기
    try {
        const day = famYmd(new Date()); if (localStorage.getItem('msgLogClean') === day) return; localStorage.setItem('msgLogClean', day);
        const old = await db.collection('msgLog').where('ts', '<', Date.now() - 30 * 864e5).limit(300).get();
        const b = db.batch(); let n = 0; old.forEach(d => { if (d.data().owner === me) { b.delete(d.ref); n++; } }); if (n) await b.commit();
    } catch (e) {}
}
// 정리는 한 번에 하나만: 이미 정리 중이면 그 정리가 끝날 때까지 기다림
//   (알림을 눌러 앱이 열릴 때 시작 정리와 겹치면 '확인 대기'가 빈 채로 먼저 열리던 문제)
let ibDrainP = null;
function ibDrain(opt) {
    if (!ibDrainP) ibDrainP = ibDrainRun(opt).finally(() => { ibDrainP = null; if (document.getElementById('ib-modal')) ibRender(); });
    return ibDrainP;
}
// 카톡 통화 상태 알림은 메시지가 아님
const IB_NOISE = /^(보이스톡|페이스톡|그룹콜)\s*(해요|연결\s*중|통화\s*중|종료|취소|부재중|.*\d{1,2}:\d{2})|^부재중\s*(보이스톡|페이스톡)/;
async function ibDrainRun(opt) {
    opt = opt || {};
    const N = ibN(), me = typeof famUser === 'function' ? famUser() : '';
    if (!N || !N.cardQueueTake || !me) return;
    // 로그인 전에는 꺼내지 않음 (잃어버리지 않게) — 알림을 눌러 막 열린 때는 로그인을 15초까지 기다림
    for (let i = 0; i < 30 && !(window.firebase && firebase.auth && firebase.auth().currentUser); i++) await new Promise(r => setTimeout(r, 500));
    if (!(window.firebase && firebase.auth && firebase.auth().currentUser)) return;
    ibBusy = true; if (document.getElementById('ib-modal')) ibRender();
    try {
        // 1) 폰 보관함 + (허용 시) 받은 문자함에서 놓친 문자 → 버퍼에 먼저 저장
        let buf = ibLS('ibBuf') || [];
        const q = await N.cardQueueTake().catch(() => ({ items: [] }));
        buf = buf.concat(q.items || []);
        try {
            const last = +(localStorage.getItem('ibSmsAt') || 0), days = last ? Math.min(14, Math.max(1, Math.ceil((Date.now() - last) / 864e5) + 1)) : (opt.days || 3);
            const s = await N.readCardSms({ days, ask: !!opt.ask });
            buf = buf.concat(s.items || []); localStorage.setItem('ibSmsAt', String(Date.now()));
        } catch (e) { /* 문자 읽기 미허용: 알림으로 받은 것만 */ }
        ibLS('ibBuf', buf);
        if (!buf.length) return;

        // 2) 이미 본 문자 거르기
        const seen = new Set(ibLS('ibSeen') || []), cards = [], smss = [], keys = new Set();
        for (const it of buf) {
            const raw = ibNorm(it.text); if (!raw) continue;
            const c = ibParseCard(raw, it.ts);
            const key = c ? c.key : 's_' + ibHash(raw);
            if (seen.has(key) || keys.has(key)) continue; keys.add(key);
            if (c) { if (ibCards[c.card]) cards.push({ ...c, raw, ts: it.ts || Date.now() }); else seen.add(key); }   // 지정 안 된 카드는 무시
            else if (ibLooksCard(raw)) {   // 카드 문자인데 형식을 못 읽음: 버리지 않고 확인 대기에 '주의'로 (직접 가계부에 넣도록)
                await db.collection('inbox').doc(key).set({ id: key, kind: 'sms', owner: me, status: 'pending', at: Date.now(), ts: it.ts || Date.now(), from: it.from || '', type: '주의', summary: '카드 문자를 자동으로 못 읽었습니다 · 원문 보고 가계부에 직접 넣어 주세요', raw });
                seen.add(key);
            }
            else smss.push({ key, raw, from: it.from || '', ts: it.ts || Date.now(), kind: it.kind === 'kakao' ? 'kakao' : it.kind === 'app' ? 'app' : 'sms', room: it.room || '', app: it.app || '', pkg: it.pkg || '', tries: it.tries || 0 });
        }

        // 3) 카드 → 가계부 확인 대기
        for (const c of cards) {
            await db.collection('inbox').doc(c.key).set({
                id: c.key, kind: 'card', owner: me, status: 'pending', at: Date.now(), ts: c.ts,
                card: c.card, member: ibCards[c.card], date: c.date, amt: c.cancel ? -c.amt : c.amt, cancel: c.cancel,
                merchant: c.merchant, category: ibCardCat(c.merchant), raw: c.raw, hm: c.hm || '', warn: c.cancel ? '' : ibCardWarn(c, cards),
                ...(c.origDate ? { origDate: c.origDate, cnt: c.cnt || 1 } : {}), ...(c.auto ? { auto: true } : {})
            });
            seen.add(c.key);
        }

        // 4) 그 밖의 문자·카톡 → 보낸 번호를 연락처 이름으로 바꾼 뒤 AI가 정리 (광고·단순 안내는 버림)
        const nums = [...new Set(smss.map(s => s.from).filter(f => /^[\d+\-\s()]{7,}$/.test(f)))];
        let names = {};
        if (nums.length && N.lookupContacts) { try { names = (await N.lookupContacts({ numbers: nums })).names || {}; } catch (e) {} }
        smss.forEach(s => { const isNum = /^[\d+\-\s()]{7,}$/.test(s.from); s.number = isNum ? s.from.replace(/[^\d+]/g, '') : ''; s.name = isNum ? (names[s.from] || '') : s.from; });
        // 최근 보낸 사람 기록(문자만, 설정에서 '안 받을 사람' 고를 때) + 안 받기로 한 번호·이름은 AI로 보내지 않고 버림
        ibSendersNote(smss.filter(s => s.kind === 'sms'));
        const blk = ibBlockList();
        for (let i = smss.length - 1; i >= 0; i--) if ((smss[i].kind === 'sms' && ibBlocked(smss[i], blk)) || (smss[i].kind === 'kakao' && IB_NOISE.test(String(smss[i].raw || '').trim()))) { seen.add(smss[i].key); smss.splice(i, 1); }
        await ibLogSave(smss, me);
        const retry = [];   // AI가 실패한 묶음은 다음 정리 때 다시 (3번까지) — 실패했다고 전부 확인 대기에 쏟지 않음
        for (let i = 0; i < smss.length; i += 15) {
            const part = smss.slice(i, i + 15);
            let out = null;
            try { out = await ibAskAI(part); } catch (e) { out = null; }
            if (!out) { part.forEach(s => { if (s.tries < 3) retry.push({ text: s.raw, ts: s.ts, from: s.from, kind: s.kind, room: s.room, app: s.app, pkg: s.pkg, tries: s.tries + 1 }); else seen.add(s.key); }); continue; }
            for (let k = 0; k < part.length; k++) {
                const s = part[k], a = out.find(o => +o.i === k) || { skip: true };
                if (a.parcel && a.parcel.invoice && typeof parcelAdd === 'function') await parcelAdd({ ...a.parcel, item: a.parcel.item || '' }).catch(() => {});
                if (a.bill && +a.bill.amount > 0 && typeof billSave === 'function') await billSave(a.bill, '문자').catch(() => {});
                // 확인 대기에는 할 일이 있는 것만: 답장 필요·일정·기한·장보기·경조사·스미싱 주의 (택배·고지서는 위에서 바로 등록, 나머지 원문은 메시지 기록에만)
                const todo = a.reply || (a.schedule && a.schedule.date) || (a.due && a.due.date) || (Array.isArray(a.shop) && a.shop.length) || (a.gj && a.gj.person) || a.type === '주의';
                if (!todo) a.skip = true;
                if (!a.skip) await db.collection('inbox').doc(s.key).set({
                    id: s.key, kind: s.kind, owner: me, status: 'pending', at: Date.now(), ts: s.ts, from: s.from, name: s.name || '', number: s.number || '', room: s.room || '', raw: s.raw, app: s.app || '', pkg: s.pkg || '', replyKo: a.reply_ko || '',
                    type: a.type || '문자', summary: a.summary || '', schedule: a.schedule && a.schedule.date ? a.schedule : null, reply: a.reply || '',
                    shop: Array.isArray(a.shop) ? a.shop.filter(x => typeof x === 'string' && x.trim()).slice(0, 10) : [],
                    gj: a.gj && a.gj.person ? { person: String(a.gj.person).slice(0, 20), event: a.gj.event || '기타' } : null,
                    due: a.due && /^\d{4}-\d{2}-\d{2}$/.test(a.due.date || '') ? { date: a.due.date, time: /^\d{1,2}:\d{2}$/.test(a.due.time || '') ? a.due.time : '', kind: a.due.kind || '기타', what: a.due.what || '' } : null
                });
                seen.add(s.key);
            }
        }
        ibLS('ibSeen', [...seen].slice(-3000));
        ibLS('ibBuf', retry);
    } catch (e) {
        console.warn('ibDrain', e);
    } finally { ibBusy = false; }
}

async function ibAskAI(list) {
    const today = typeof famYmd === 'function' ? famYmd(new Date()) : new Date().toISOString().slice(0, 10);
    const sys = `너는 정우설의 문자·카톡 비서다. 오늘은 ${today}. 받은 문자·카톡 목록을 보고 JSON 배열만 출력한다 (설명·코드블록 없이).
각 문자마다 {"i":번호,"skip":true|false,"type":"주의|택배|예약|병원|고지서|일정|개인|업무|기타","summary":"한 줄 요약(누가·무엇·언제)","schedule":{"date":"YYYY-MM-DD","time":"HH:MM 또는 빈칸","title":"일정 제목","place":"장소 또는 빈칸"} 또는 null,"reply":"답장 초안 또는 빈칸","reply_ko":"중국어 답장의 한국어 뜻 또는 빈칸","shop":["장볼 물건"] 또는 [],"parcel":{"company":"택배사","invoice":"운송장 번호(숫자만)","item":"물건 이름 또는 빈칸"} 또는 null,"gj":{"person":"당사자 이름","event":"결혼|장례|돌·백일|생일·회갑·칠순|병문안|개업·이사|기타"} 또는 null,"due":{"date":"YYYY-MM-DD","time":"HH:MM 또는 빈칸","kind":"기프티콘|납부|무료취소|잔금|반납|만료|기타","what":"짧은 이름"} 또는 null,"bill":{"kind":"관리비|전기|가스|수도|통신|기타","ym":"YYYY-MM","amount":숫자} 또는 null}
규칙:
- 정우설이 할 일이 있는 것만 남긴다: 답장해야 할 것(reply), 날짜가 있는 일정(schedule), 기한(due), 장보기(shop), 경조사(gj), 스미싱 주의. 택배(parcel)·고지서(bill)는 채우되 skip:true여도 된다.
  안부·감정 표현·뉴스·정보 공유·잡담·통화 알림처럼 할 일이 없으면 아는 사람이 보낸 것이라도 skip:true.
- 스미싱·피싱 의심(모르는 번호가 링크만 보냄, 국제발신의 계정·연락처 등록/결제/택배 주소 확인 요구, 가족·지인 사칭, 단축 URL 클릭 유도 등)은 type:"주의", summary는 "스미싱 의심 — 링크 누르지 말 것"처럼 쓰고 reply는 반드시 빈칸.
- 광고·홍보·단순 결제/배송완료 안내·스팸처럼 할 일이 없는 문자는 skip:true.
- 날짜·시간이 정해진 방문·예약·진료·약속·납부기한이 있으면 schedule을 채운다. 연도가 없으면 오늘 이후 가장 가까운 날짜.
- 답장이 필요한 문자(아는 사람·업체의 질문, 확인 요청, 택배기사 문의 등)에만 reply를 쓴다. 정체가 불분명한 번호에는 쓰지 않는다. 정우설이 보내는 짧고 공손한 존댓말 1~2문장.
- 기한이 있는 것은 due에 넣는다: 기프티콘·쿠폰·상품권 유효기간(kind 기프티콘, what은 상품명), 고지서·카드대금 납부기한(납부), 예약의 무료취소 기한(무료취소)·잔금일(잔금), 대여 반납일(반납), 포인트·마일리지·멤버십 소멸일(만료).
  기프티콘 선물 문자·카톡은 광고가 아니므로 skip하지 않는다.
- 아파트 관리비·전기·가스·수도·통신 요금 고지(청구) 문자에 청구 금액이 있으면 bill을 채운다. ym은 청구된 달(예: '11월분'이면 그 해 11월), amount는 원 단위 숫자. 카드 결제 승인 문자는 bill이 아니다.
- 택배 문자·알림톡(발송·출발·도착 예정)에 운송장 번호가 있으면 parcel을 채운다. 배송완료 안내라도 운송장이 있으면 parcel을 채운다(skip:true여도 됨).
- 청첩장·부고·돌잔치 등 경조사 알림은 type "경조사", gj에 당사자와 종류, 식 날짜는 schedule에 넣는다.
- '연락처 등록됨'으로 표시된 보낸 사람은 아는 사람이다(가족·지인). 아는 사람의 문자는 스미싱으로 보지 않는다.
- 카톡 대화방 메시지: 일정·약속, 장보기 부탁("올 때 우유", "휴지 사와"), 그리고 정우설에게 묻거나 확인·답을 기다리는 메시지("몇 시에 와?", "이거 괜찮아?", "주말에 시간 돼?")는 뽑는다. 장볼 물건은 shop에 물건 이름만.
  답을 기다리는 메시지에는 reply에 정우설이 카톡으로 보낼 짧은 답장 초안을 쓴다 (대화방 분위기에 맞게: 가족·친구면 편한 말투, 단체방·어른이면 존댓말). 모르는 사실(시간·장소 등)은 지어내지 말고 "○시쯤"처럼 빈칸으로 둔다.
  공지·보고형 대화방(모임·동호회·아파트·친목회 공지 등): 날짜가 있는 모임·행사·회비 납부는 schedule·due로, 참석 여부를 묻는 공지는 reply에 참석/불참 답 초안.
  축하·경조사 단체방: 승진·생일·출산·결혼·개업 소식이 처음 올라오면 type "경조사", gj에 당사자와 종류, reply에 정우설이 보낼 축하 한마디 초안(남들과 겹치지 않게 짧고 진심 있게). 부고는 위로 문구 초안과 빈소·발인 일정을 schedule에. 같은 소식에 이어지는 다른 사람들의 축하 메시지는 skip:true.
  인사·감탄·이모티콘·사진만 같은 잡담, 정우설과 상관없는 다른 사람끼리의 대화는 skip:true.
- 위챗·회사 메신저 등 앱 메시지(대화방 표시 앞에 앱 이름): 업무 대화도 그대로 정리한다. 중국어 메시지는 summary를 한국어 번역으로 쓴다(뜻을 그대로, 보낸 사람 이름 포함).
  점검·회의·보고 기한은 schedule·due로. 정우설에게 묻거나 요청하는 메시지에는 reply 초안을 받은 언어로 쓰고(중국어면 중국어, 직장 존댓말), 중국어 reply일 때만 reply_ko에 한국어 뜻을 쓴다.
  단체방에서 다른 사람끼리 주고받는 업무 대화라도 공지·지시·일정·수치 보고처럼 알아 둘 내용이면 skip하지 않는다. 인사·"收到"·"好的"·"확인했습니다" 같은 짧은 응답은 skip:true.
- 문자에 없는 내용은 지어내지 않는다.`;
    const who = s => s.name ? `${s.name}${s.number ? ' (연락처 등록됨)' : ''}` : (s.from || '알 수 없음');
    const user = list.map((s, i) => `[${i}] ${s.kind === 'kakao' ? '카톡 · 대화방: ' + (s.room || '') + ' · ' : s.kind === 'app' ? (s.app || '메신저') + ' · 대화방: ' + (s.room || '') + ' · ' : '문자 · '}보낸사람: ${who(s)} | 받은시각: ${new Date(s.ts).toLocaleString('ko-KR')}\n${s.raw}`).join('\n\n');
    const r = await famCallAI(sys, user, { maxTokens: 3000 });
    const m = String(r.text || '').match(/\[[\s\S]*\]/);
    return m ? JSON.parse(m[0]) : null;
}

// ── 확인 대기 목록 (내 것만) ─────────────────────────────
function ibListen() {
    const me = typeof famUser === 'function' ? famUser() : '';
    if (ibUnsub || !me || typeof db === 'undefined') return;
    ibUnsub = db.collection('inbox').where('owner', '==', me).where('status', '==', 'pending').onSnapshot(s => {
        ibItems = s.docs.map(d => d.data()).sort((a, b) => (b.ts || 0) - (a.ts || 0));
        const ids = new Set(ibItems.map(x => x.id)); ibHide.forEach(id => { if (!ids.has(id)) ibHide.delete(id); });
        ibRenderBar();
        if (document.getElementById('ib-modal')) ibRender();
    }, () => {});
}
// 누르는 즉시 목록에서 내리는 항목 (저장이 늦어도 화면은 바로 반응, 실패하면 되돌림)
let ibHide = new Set(), ibLastHtml = '';
const ibVis = () => ibItems.filter(x => !ibHide.has(x.id));
function ibRenderBar() {
    const el = document.getElementById('ib-bar'); if (!el) return;
    const items = ibVis();
    if (!items.length) { el.innerHTML = ''; return; }
    const nc = items.filter(x => x.kind === 'card').length, ns = items.filter(x => x.kind !== 'card' && x.schedule).length, nr = items.filter(x => x.reply).length, nd = items.filter(x => x.due).length;
    const parts = [nc && `가계부 ${nc}`, ns && `일정 ${ns}`, nd && `기한 ${nd}`, nr && `답장 ${nr}`].filter(Boolean);
    el.innerHTML = `<button class="ib-bar" onclick="ibOpen()">${fi('list')}<span>확인 대기 <b>${items.length}</b>건${parts.length ? ' · ' + parts.join(' · ') : ''}</span>${fi('expand')}</button>`;
}
function ibOpen() {
    if (!document.getElementById('ib-modal')) {
        const m = document.createElement('div');
        m.id = 'ib-modal'; m.className = 'ib-dim'; m.style.display = 'flex';
        m.onclick = e => { if (e.target === m) ibClose(); };
        m.innerHTML = '<div class="ib-sheet"><div class="ib-head"><b>확인 대기</b><button class="fam-x" onclick="ibClose()">✕</button></div><div id="ib-body"></div></div>';
        document.body.appendChild(m);
        history.pushState({ ib: 1 }, '', '');
        ibLastHtml = '';
    }
    ibRender();
    ibTargetsLoad().then(() => { if (ibTargets.size) ibRender(); });
}
function ibClose() { const m = document.getElementById('ib-modal'); if (m) m.remove(); }
const ibWon = n => (n < 0 ? '-' : '') + Math.abs(n).toLocaleString('ko-KR') + '원';
const ibMD = d => { const p = String(d || '').split('-'); return p.length === 3 ? `${+p[1]}/${+p[2]}` : d; };
function ibRender() {
    const b = document.getElementById('ib-body'); if (!b) return;
    const items = ibVis();
    if (!items.length) { ibPaint(b, ibBusy ? '<div class="ib-empty"><span class="fam-spin"></span> 새 메시지를 정리하는 중…</div>' : '<div class="ib-empty">확인할 항목이 없습니다.</div>'); return; }
    const cards = items.filter(x => x.kind === 'card'), smss = items.filter(x => x.kind !== 'card');
    const cats = c => EXP_CATS.map(x => `<option ${x === c ? 'selected' : ''}>${x}</option>`).join('');
    let h = '';
    if (cards.length) {
        h += `<div class="ib-sec"><span>가계부 반영 ${cards.length}건</span><button class="fam-btn pri" onclick="ibCardAll()">모두 반영</button></div>`;
        h += cards.map(c => `<div class="ib-item" data-ib="${c.id}">
            <div class="ib-row"><span class="ib-date">${ibMD(c.date)}</span><span class="ib-name">${famEsc(c.merchant)}${c.cancel ? ' <em class="ib-tag">취소</em>' : ''}${c.warn ? ` <em class="ib-tag warn">⚠ ${famEsc(c.warn)}</em>` : ''}</span><b class="ib-amt ${c.cancel ? 'minus' : ''}">${ibWon(c.amt)}</b></div>
            ${c.cancel ? (() => { const p = ibCancelPair(c), o = Array.isArray(p) ? p[0] : p; return `<div class="ib-sub">${c.origDate ? `${ibMD(c.origDate)} 거래${c.cnt > 1 ? ' ' + c.cnt + '건' : ''} 취소 · ` : ''}${o ? `원 결제 ${ibMD(o.date)} ${famEsc(String(o.memo || '').split(' · ')[0])}${Array.isArray(p) ? ' 외 ' + (p.length - 1) + '건' : ''} 와 상쇄` : '원 결제가 가계부에 없음 · 원 결제를 같이 넣어 상쇄'}</div>`; })() : ''}
            <div class="ib-row"><select id="ibc-${c.id}" class="fam-sel ib-cat">${cats(c.category)}</select><span class="ib-sub">${famEsc(c.member)}</span>
            <button class="fam-btn" onclick="ibSkip('${c.id}')">제외</button><button class="fam-btn pri" onclick="ibCardOk('${c.id}')">반영</button></div>
            <input id="ibm-${c.id}" class="fam-in ib-memo" placeholder="기록 (선택) · 예: 부모님 선물, 회사 비용 청구" maxlength="60"></div>`).join('');
    }
    if (smss.length) {
        h += `<div class="ib-sec"><span>문자·카톡 ${smss.length}건</span></div>`;
        h += smss.map(s => {
            const sc = s.schedule;
            return `<div class="ib-item" data-ib="${s.id}">
            <div class="ib-row"><em class="ib-tag${s.type === '주의' ? ' warn' : ''}">${famEsc(s.type || '문자')}</em><span class="ib-name">${famEsc(s.summary || s.raw.slice(0, 60))}</span></div>
            <div class="ib-sub">${s.kind === 'kakao' || s.kind === 'app' ? famEsc((s.kind === 'kakao' ? '카톡' : s.app || '메신저') + ' · ') + famEsc(s.room && s.room !== s.from ? s.room + ' · ' : '') : ''}${famEsc(s.name || s.from || '')} · ${new Date(s.ts).toLocaleString('ko-KR', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })}</div>
            <details class="ib-raw" data-raw="${s.id}"><summary>원문</summary>${famEsc(s.raw)}</details>
            ${sc ? `<div class="ib-sch">${fi('calendar')}<span>${ibMD(sc.date)}${sc.time ? ' ' + famEsc(sc.time) : ''} ${famEsc(sc.title || '')}${sc.place ? ' · ' + famEsc(sc.place) : ''}</span><button class="fam-btn pri" onclick="ibSchOk('${s.id}',this)">일정 등록</button></div>` : ''}
            ${s.reply ? `<textarea id="ibr-${s.id}" class="fam-in ib-reply" rows="2">${famEsc(s.reply)}</textarea>${s.replyKo ? `<div class="ib-sub">뜻: ${famEsc(s.replyKo)}</div>` : ''}` : ''}
            ${s.gj ? (() => { const h = typeof fmGjFor === 'function' ? fmGjFor(s.gj.person + ' ' + (s.summary || '')) : []; return `<div class="ib-sch">${fi('book')}<span>${famEsc(s.gj.person)} ${famEsc(s.gj.event)}${h.length ? '<br><small class="ib-sub">지난 기록: ' + h.map(g => `${String(g.date).slice(0, 7)} ${g.event} ${g.dir} ${(+g.amt).toLocaleString('ko-KR')}원`).map(famEsc).join(' · ') + '</small>' : '<br><small class="ib-sub">주고받은 기록 없음</small>'}</span><button class="fam-btn pri" onclick="fmGjForm(null,{person:${JSON.stringify(s.gj.person).replace(/"/g, '&quot;')},event:${JSON.stringify(s.gj.event).replace(/"/g, '&quot;')}})">장부 기록</button></div>`; })() : ''}
            ${s.due ? `<div class="ib-sch">${fi('clock')}<span>${ibMD(s.due.date)}${s.due.time ? ' ' + famEsc(s.due.time) : ''} ${famEsc(s.due.kind)}${s.due.what ? ' · ' + famEsc(s.due.what) : ''}<br><small class="ib-sub">${famEsc(ibDueWhen(s.due).label)}</small></span><button class="fam-btn pri" onclick="ibDueOk('${s.id}',this)">알림 받기</button></div>` : ''}
            ${s.shop && s.shop.length ? `<div class="ib-sch">${fi('cart')}<span>장보기: ${s.shop.map(famEsc).join(', ')}</span><button class="fam-btn pri" onclick="ibShopOk('${s.id}',this)">장보기 추가</button></div>` : ''}
            <div class="ib-row ib-acts ib-wrap">${s.reply ? ibSendBtns(s) : ''}${s.number && !s.reply ? `<button class="fam-btn" onclick="ibN().dial({number:'${s.number}'})">전화</button>` : ''}<button class="fam-btn" onclick="ibSkip('${s.id}')">확인 완료</button></div></div>`;
        }).join('');
    }
    ibPaint(b, h);
}
// 내용이 같으면 다시 그리지 않음(누르는 도중 버튼이 바뀌어 터치가 씹히던 문제). 다시 그릴 땐 고른 분류·고친 답장·펼친 원문·스크롤 유지
function ibPaint(b, h) {
    if (h === ibLastHtml && b.firstChild) return;
    const keep = {}, open = new Set(), sh = b.closest('.ib-sheet'), top = sh ? sh.scrollTop : 0;
    b.querySelectorAll('select[id^="ibc-"],textarea[id^="ibr-"],input[id^="ibm-"]').forEach(e => { keep[e.id] = e.value; });
    b.querySelectorAll('details[data-raw]').forEach(e => { if (e.open) open.add(e.dataset.raw); });
    b.innerHTML = h; ibLastHtml = h;
    Object.keys(keep).forEach(k => { const e = document.getElementById(k); if (e) e.value = keep[k]; });
    b.querySelectorAll('details[data-raw]').forEach(e => { if (open.has(e.dataset.raw)) e.open = true; });
    if (sh) sh.scrollTop = top;
}
// 버튼 즉시 반응: 항목을 바로 내리고 저장, 실패하면 되살림
async function ibAct(ids, fn, fail) {
    ids = [].concat(ids).filter(id => !ibHide.has(id)); if (!ids.length) return;
    ids.forEach(id => ibHide.add(id)); ibRender(); ibRenderBar();
    try { await fn(); }
    catch (e) { ids.forEach(id => ibHide.delete(id)); ibRender(); ibRenderBar(); famToast((fail || '처리 실패') + ': ' + e.message); }
}
// 일부만 처리하는 버튼(일정·알림·장보기): 누른 버튼만 잠금
function ibBtnBusy(btn, on, txt) { if (!btn || !btn.tagName) return; if (on) { btn.dataset.t = btn.textContent; btn.disabled = true; btn.textContent = txt || '처리 중…'; } else { btn.disabled = false; btn.textContent = btn.dataset.t || btn.textContent; } }
const ibGet = id => ibItems.find(x => x.id === id);
// 답장 보내기: 문자는 받은 번호로 문자 앱, 카톡은 카톡 친구 선택 화면으로 (전송은 직접)
const ibReplyText = id => (document.getElementById('ibr-' + id) || {}).value || '';
// 알림 답장 칸으로 바로 보낼 수 있는 방 (카톡·위챗 등, 최근 24시간 안에 메시지가 온 방)
let ibTargets = new Set();
async function ibTargetsLoad() { const N = ibN(); if (!N || !N.replyTargets) return; try { ibTargets = new Set(((await N.replyTargets()).items || []).map(t => t.pkg + '|' + t.room)); } catch (e) {} }
const ibPkgOf = s => s.kind === 'kakao' ? 'com.kakao.talk' : s.pkg || '';
async function ibDirect(id) {
    const s = ibGet(id), text = ibReplyText(id).trim(); if (!s || !text) return;
    const where = `${s.kind === 'kakao' ? '카톡' : s.app || '메신저'} '${s.room}'`;
    if (!confirm(`${where}에 보낼까요?\n\n${text}`)) return;
    const r = await ibN().replySend({ pkg: ibPkgOf(s), room: s.room, text }).catch(e => ({ sent: false, err: e.message }));
    if (r.sent) { famToast(where + '에 보냈습니다'); ibSkip(id); } else famToast('보내지 못했습니다: ' + (r.err || ''));
}
function ibSendBtns(s) {
    const N = ibN(), b = [];
    if (N && N.replySend && s.room && ibTargets.has(ibPkgOf(s) + '|' + s.room)) b.push(`<button class="fam-btn pri" onclick="ibDirect('${s.id}')">바로 보내기</button>`);
    else if (s.kind === 'app' && s.pkg && N && N.openApp) b.push(`<button class="fam-btn" onclick="famCopy(ibReplyText('${s.id}'));ibN().openApp({pkg:'${s.pkg}'})">복사 후 ${famEsc(s.app || '앱')} 열기</button>`);
    if (s.number && N && N.smsTo) b.push(`<button class="fam-btn" onclick="ibN().smsTo({number:'${s.number}',text:ibReplyText('${s.id}')})">문자로</button>`);
    if (N && N.kakaoShare) b.push(`<button class="fam-btn" onclick="ibN().kakaoShare({text:ibReplyText('${s.id}')})">카톡으로</button>`);
    if (s.number && N && N.dial) b.push(`<button class="fam-btn" onclick="ibN().dial({number:'${s.number}'})">전화</button>`);
    b.push(`<button class="fam-btn" onclick="famCopy(ibReplyText('${s.id}'))">복사</button>`);
    if (!N) b.push(`<button class="fam-btn" onclick="famShare(ibReplyText('${s.id}'))">보내기</button>`);
    return b.join('');
}
// 마감 알림 시각: 기프티콘·만료는 7일 전, 무료취소·잔금은 전날 저녁, 납부·반납은 전날 아침
function ibDueWhen(d) {
    const base = new Date(d.date + 'T' + (d.time || '09:00') + ':00'), at = new Date(base);
    let label;
    if (/기프티콘|만료/.test(d.kind)) { at.setDate(at.getDate() - 7); at.setHours(9, 0, 0, 0); label = '7일 전 아침 9시에 알림'; }
    else if (/무료취소|잔금/.test(d.kind)) { at.setDate(at.getDate() - 1); at.setHours(19, 0, 0, 0); label = '전날 저녁 7시에 알림'; }
    else { at.setDate(at.getDate() - 1); at.setHours(9, 0, 0, 0); label = '전날 아침 9시에 알림'; }
    if (at.getTime() < Date.now() + 6e4) { const t = new Date(Date.now() + 10 * 6e4); return { at: Math.min(base.getTime() - 3600e3, t.getTime()) > Date.now() ? Math.min(base.getTime() - 3600e3, t.getTime()) : t.getTime(), label: '기한이 가까워 곧 알림' }; }
    return { at: at.getTime(), label };
}
async function ibDueOk(id, btn) {
    const s = ibGet(id); if (!s || !s.due || (btn && btn.disabled)) return;
    ibBtnBusy(btn, true);
    const w = ibDueWhen(s.due), title = `${s.due.what || s.summary || '기한'} ${s.due.kind} ${ibMD(s.due.date)}${s.due.time ? ' ' + s.due.time : ''}`;
    try {
        await agRemindAdd({ at: w.at, title, text: s.summary || '', kind: 'due' });
        const rest = s.reply || s.schedule || (s.shop && s.shop.length);
        await db.collection('inbox').doc(id).update(rest ? { due: null } : { status: 'done', doneAt: Date.now(), due: null });
        famToast('알림을 걸었습니다 · ' + w.label);
    } catch (e) { ibBtnBusy(btn, false); famToast('알림 실패: ' + e.message); }
}
async function ibShopOk(id, btn) {
    const s = ibGet(id); if (!s || !s.shop || !s.shop.length || (btn && btn.disabled)) return;
    ibBtnBusy(btn, true);
    try {
        const b = db.batch(); s.shop.forEach((t, i) => { const sid = 'shop_' + Date.now() + '_' + i; b.set(db.collection('shoppingList').doc(sid), { id: sid, text: t, done: false, by: famUser(), createdAt: Date.now() + i, src: s.kind }); });
        await b.commit();
        await db.collection('inbox').doc(id).update(s.reply || s.schedule || s.due ? { shop: [] } : { status: 'done', doneAt: Date.now() });
        famToast('장보기에 ' + s.shop.length + '개 추가했습니다');
    } catch (e) { ibBtnBusy(btn, false); famToast('추가 실패: ' + e.message); }
}
// 한 번만: 예전 방식으로 쌓인 '할 일 없는 메시지'(답장·일정·기한·장보기 없음)를 확인 대기에서 내림 (원문은 메시지 기록에 남아 있음)
// 예전에 원 결제 없이 들어간 카드 취소(+만 잡힘) 정리: 짝을 다시 찾고, 없으면 원 결제를 넣어 상쇄 (한 번)
async function ibFixOrphanCancel(tries) {
    try {
        if (localStorage.getItem('ibOrphan1')) return;
        if (typeof anaAll !== 'function' || !anaAll().length) { if ((tries || 0) < 6) setTimeout(() => ibFixOrphanCancel((tries || 0) + 1), 10000); return; }
        const orphans = anaAll().filter(e => e.type === '지출' && e.amt < 0 && e.src === 'card' && !e.cancelOf && e.id);
        for (const e of orphans) {
            let origDate = '';
            if (e.id.startsWith('as_')) { const d = await db.collection('inbox').doc(e.id.slice(3)).get().catch(() => null); if (d && d.exists) origDate = d.data().origDate || ''; }
            const merchant = String(e.memo || '').replace(/\s*\(취소\).*$/, '').split(' · ')[0];
            const p = ibCancelPair({ amt: e.amt, merchant, date: e.date, origDate }), os = !p ? [] : Array.isArray(p) ? p : [p];
            const b = db.batch();
            if (os.length) { os.forEach(o => b.update(db.collection('assets').doc(o.id), { canceledBy: e.id })); b.update(db.collection('assets').doc(e.id), { cancelOf: os.map(o => o.id).join(',') }); }
            else {
                const oid = e.id + '_o';
                b.set(db.collection('assets').doc(oid), { id: oid, member: e.member || '정우설', date: origDate || e.date, type: '지출', category: e.category || '기타지출', pay: '카드', amt: -e.amt, memo: merchant + ' (원 결제 · 취소 문자로 추가)', src: 'card', canceledBy: e.id });
                b.update(db.collection('assets').doc(e.id), { cancelOf: oid });
            }
            await b.commit();
        }
        localStorage.setItem('ibOrphan1', '1');
        if (orphans.length) famToast(`카드 취소 ${orphans.length}건을 원 결제와 맞췄습니다`);
    } catch (e) { console.warn('ibFixOrphanCancel', e); }
}
// 이미 짝지어진 취소를 원 결제 날짜로 옮김 (그날 지출이 취소만큼 줄도록) — 한 번
async function ibMoveCancelDate(tries) {
    try {
        if (localStorage.getItem('ibCancelDate1')) return;
        if (!localStorage.getItem('ibOrphan1')) { if ((tries || 0) < 8) setTimeout(() => ibMoveCancelDate((tries || 0) + 1), 10000); return; }
        const all = anaAll(), byId = {}; all.forEach(e => { if (e.id) byId[e.id] = e; });
        let n = 0;
        for (const e of all.filter(x => x.type === '지출' && x.amt < 0 && x.cancelOf && x.id)) {
            const o = byId[String(e.cancelOf).split(',')[0]]; if (!o || !o.date || o.date === e.date) continue;
            const memo = String(e.memo || '').replace(/\s*\(취소\)/, ` (취소 ${ibMD(e.date)})`);
            await db.collection('assets').doc(e.id).update({ date: o.date, cancelAt: e.cancelAt || e.date, memo }); n++;
        }
        localStorage.setItem('ibCancelDate1', '1');
        if (n) famToast(`카드 취소 ${n}건을 원 결제 날짜로 옮겼습니다`);
    } catch (e) { console.warn('ibMoveCancelDate', e); }
}
async function ibCleanOld() {
    try {
        if (localStorage.getItem('ibClean1')) return;
        const me = famUser(); if (!me) return;
        const q = await db.collection('inbox').where('owner', '==', me).where('status', '==', 'pending').get();
        const b = db.batch(); let n = 0;
        q.forEach(d => { const x = d.data(); if (x.kind !== 'card' && !x.reply && !(x.schedule && x.schedule.date) && !(x.due && x.due.date) && !(x.shop && x.shop.length) && !x.gj && x.type !== '주의') { b.update(d.ref, { status: 'skip', doneAt: Date.now() }); n++; } });
        if (n) await b.commit();
        localStorage.setItem('ibClean1', '1');
    } catch (e) {}
}
async function ibSkip(id) { await ibAct(id, () => db.collection('inbox').doc(id).update({ status: 'skip', doneAt: Date.now() })); }
const ibMemo = id => ((document.getElementById('ibm-' + id) || {}).value || '').trim();
// 가계부 규칙: 결제는 지출 +금액, 취소는 지출 -금액(합계에서 빠짐). 원 결제를 찾으면 서로 연결하고 분류도 원 결제를 따름
async function ibCardSave(c, cat, note) {
    const aid = 'as_' + c.id, amt = c.cancel ? -Math.abs(c.amt) : Math.abs(c.amt);
    const pair = c.cancel && !c.noPair ? ibCancelPair({ ...c, amt }) : null, origs = !pair ? [] : Array.isArray(pair) ? pair : [pair], orig = origs[0] || null;
    const category = orig && (!cat || cat === c.category) ? orig.category : (cat || c.category);
    const b = db.batch();
    // 취소는 원 결제 날짜에 붙여 그날 지출에서 바로 빠지게 (실제 취소일은 cancelAt·메모에 남김)
    const onDate = !c.cancel ? c.date : orig ? orig.date : (c.origDate || c.date);
    const cancelTag = c.cancel ? (onDate !== c.date ? ` (취소 ${ibMD(c.date)})` : ' (취소)') : '';
    b.set(db.collection('assets').doc(aid), { id: aid, member: (orig && orig.member) || c.member || '정우설', date: onDate, type: '지출', category, pay: '카드', amt, memo: c.merchant + cancelTag + (note ? ' · ' + note : ''), src: 'card', ...(c.cancel ? { cancelAt: c.date } : {}), ...(orig ? { cancelOf: origs.map(o => o.id).filter(Boolean).join(',') } : {}) });
    origs.forEach(o => { if (o && o.id) b.update(db.collection('assets').doc(o.id), { canceledBy: aid }); });
    if (c.cancel && !origs.length) {   // 원 결제가 가계부에 없음(승인 문자 놓침 등): 원 결제를 같이 넣어 서로 상쇄 → 취소만 +로 잡히지 않게
        const oid = aid + '_o';
        b.set(db.collection('assets').doc(oid), { id: oid, member: c.member || '정우설', date: c.origDate || c.date, type: '지출', category, pay: '카드', amt: Math.abs(c.amt), memo: c.merchant + ' (원 결제 · 취소 문자로 추가)', src: 'card', canceledBy: aid });
        b.update(db.collection('assets').doc(aid), { cancelOf: oid });
    }
    b.update(db.collection('inbox').doc(c.id), { status: 'done', doneAt: Date.now(), assetId: aid });
    await b.commit();
}
async function ibCardOk(id) {
    const c = ibGet(id); if (!c) return;
    const sel = document.getElementById('ibc-' + id), cat = sel && sel.value, note = ibMemo(id);
    await ibAct(id, async () => { await ibCardSave(c, cat, note); famToast(`${c.merchant} ${ibWon(c.amt)} 가계부에 반영`); }, '반영 실패');
}
async function ibCardAll() {
    const cs = ibVis().filter(x => x.kind === 'card'); if (!cs.length) return;
    const cats = {}, notes = {}; cs.forEach(c => { const sel = document.getElementById('ibc-' + c.id); cats[c.id] = sel && sel.value; notes[c.id] = ibMemo(c.id); });
    cs.forEach(c => ibHide.add(c.id)); ibRender(); ibRenderBar();
    let n = 0;
    for (const c of cs) { try { await ibCardSave(c, cats[c.id], notes[c.id]); n++; } catch (e) { ibHide.delete(c.id); } }
    ibRender(); ibRenderBar();
    famToast(n + '건을 가계부에 반영했습니다' + (n < cs.length ? ` · ${cs.length - n}건 실패` : ''));
}
async function ibSchOk(id, btn) {
    const s = ibGet(id); if (!s || !s.schedule || (btn && btn.disabled)) return;
    ibBtnBusy(btn, true, '등록 중…');
    const sc = s.schedule, sid = 'sch_' + Date.now(), time = /^\d{1,2}:\d{2}$/.test(sc.time || '') ? sc.time : '';
    try {
        await db.collection('schedules').doc(sid).set({ id: sid, date: sc.date, priority: '일반', member: s.owner, category: '개인', timeType: time ? 'timed' : 'allday', startTime: time, endTime: '', place: sc.place || '', memo: sc.title || s.summary, repeat: null, src: 'sms' });
        await db.collection('inbox').doc(id).update(s.reply || s.due || (s.shop && s.shop.length) ? { schedule: null, schDone: sid } : { status: 'done', doneAt: Date.now(), schDone: sid });
        famToast(`${ibMD(sc.date)} 일정에 등록했습니다`);
    } catch (e) { ibBtnBusy(btn, false); famToast('등록 실패: ' + e.message); }
}

// ── 설정 화면 ─────────────────────────────────────────────
function ibSetHtml() {
    if (!ibN()) return '';
    return `<div class="fam-box"><h4>📥 문자·카톡 비서</h4>
        <div class="fam-note" style="margin:0 0 8px">카드 결제는 가계부 확인 대기로, 택배·예약 등은 요약·일정·답장 초안으로 올립니다. 인증번호 문자는 저장하지 않습니다.</div>
        <div id="ib-state" class="fs-perm">권한 확인 중…</div>
        ${ibN().kakaoRooms ? `<div class="fs-row"><div><b>카톡 받을 방</b><small id="ib-rooms">불러오는 중…</small></div><button class="fam-btn" onclick="ibRoomsOpen()">방 고르기</button></div>` : ''}
        ${ibN().msgApps ? `<div class="fs-row"><div><b>알림 받을 앱</b><small>위챗·회사 메신저 등 · 본인 화면에만</small></div><button class="fam-btn" onclick="ibAppsOpen()">앱 고르기</button></div>` : ''}
        <div class="fs-row"><div><b>문자 안 받을 사람</b><small>${ibBlockList().length ? ibBlockList().length + '명 · 광고는 AI가 걸러냄' : '없음 · 광고는 AI가 걸러냄'}</small></div><button class="fam-btn" onclick="ibBlockOpen()">편집</button></div>
        ${typeof kkSetHtml === 'function' ? kkSetHtml() : ''}
        <div class="fs-row"><div><b>가계부에 넣을 카드</b><small>끝 4자리와 사용자 (예: 1089 정우설)</small></div></div>
        <input class="fam-in" style="margin-top:6px" value="${famEsc(Object.entries(ibCards).map(([k, v]) => k + ' ' + v).join(', '))}" placeholder="예: 1089 정우설" onchange="ibSetCards(this.value)">
        <div class="fam-btns"><button class="fam-btn pri" onclick="ibCheckNow(this)">지금 문자 확인</button></div>
    </div>`;
}
async function ibStateRefresh() {
    const el = document.getElementById('ib-state'), N = ibN(); if (!el || !N) return;
    try {
        const s = await N.cardState(), k = N.kakaoRooms ? await N.kakaoRooms().catch(() => ({})) : {};
        // 허용된 건 ✓ 표시만, 꺼진 것만 버튼
        const items = [['알림 읽기', s.listener, "ibN().openCardListenerSettings()"], ['문자함', s.sms, 'ibAskSms()']];
        if (N.lookupContacts) items.push(['연락처', k.contacts, 'ibAskContacts()']);
        const off = items.filter(x => !x[1]);
        el.innerHTML = items.map(([n, ok, fn]) => ok ? `<span class="ok">✓ ${n}</span>` : `<button class="fam-btn" onclick="${fn}">${n} 허용</button>`).join('') +
            (off.length ? `<div class="fam-note" style="width:100%;margin:4px 0 0">버튼이 회색으로 막혀 있으면: 폰 설정 → 애플리케이션 → 설연 → ⋮ → '제한된 설정 허용'</div>` : '');
    } catch (e) { el.textContent = '새 버전 앱(APK)이 필요합니다'; }
    ibRoomsRender();
}
function ibSetCards(v) {
    const o = {}; String(v).split(/[,\n]/).forEach(p => { const m = p.trim().match(/^(\d{4})\s*(.*)$/); if (m) o[m[1]] = m[2].trim() || famUser(); });
    ibCards = Object.keys(o).length ? o : IB_CARD_DEFAULT; ibLS('ibCards', ibCards); famToast('카드: ' + Object.keys(ibCards).join(', '));
}
async function ibAskContacts() { try { await ibN().lookupContacts({ numbers: [], ask: true }); famToast('연락처를 허용했습니다'); } catch (e) { famToast('연락처가 허용되지 않았습니다'); } ibStateRefresh(); }
// 설정에는 한 줄 요약만, 방 고르기는 별도 창(검색 + 스크롤)
async function ibRoomsRender() {
    const el = document.getElementById('ib-rooms'), N = ibN(); if (!el || !N || !N.kakaoRooms) return;
    try {
        const r = await N.kakaoRooms(), allow = r.allow || [], seen = r.seen || [];
        el.textContent = `받는 방 ${allow.length}개 · 알림 온 방 ${seen.length}개`;
    } catch (e) { el.textContent = '불러오지 못했습니다'; }
}
let ibRoomQ = '';
async function ibRoomsOpen() {
    const N = ibN(); if (!N || !N.kakaoRooms) return;
    const r = await N.kakaoRooms().catch(() => ({})), allow = new Set(r.allow || []), seen = [...(r.seen || [])];
    allow.forEach(a => { if (!seen.some(x => x.room === a)) seen.push({ room: a, group: false, added: true }); });
    const hid = new Set(ibLS('ibRoomHide') || []);
    for (let i = seen.length - 1; i >= 0; i--) if (hid.has(seen[i].room) && !allow.has(seen[i].room)) seen.splice(i, 1);
    // 받는 방 먼저, 그다음 최근 알림 순
    const list = seen.sort((a, b) => (allow.has(b.room) - allow.has(a.room)) || ((b.ts || 0) - (a.ts || 0)));
    famSheet(`<div class="fam-h"><b>카톡 받을 방</b><button class="fam-x" onclick="famSheetClose();ibRoomsRender()">✕</button></div>
        <input class="fam-in" id="ib-room-q" placeholder="방 이름 검색" value="${famEsc(ibRoomQ)}" oninput="ibRoomQ=this.value;ibRoomFilter()" style="margin:0 0 8px">
        <div id="ib-room-list" style="max-height:52vh;overflow-y:auto;border:1px solid #e2e8f0;border-radius:12px;padding:4px 10px">
            ${list.length ? list.map(x => `<label class="fam-chk ib-room" data-n="${famEsc(x.room.toLowerCase())}" style="display:flex"><input type="checkbox" ${allow.has(x.room) ? 'checked' : ''} onchange="ibRoomToggle(this.dataset.r,this.checked)" data-r="${famEsc(x.room)}"> <span style="flex:1;margin-left:6px">${famEsc(x.room)}</span>${x.group ? '<em class="ib-tag">단체</em>' : ''}${x.added ? '<em class="ib-tag">직접</em>' : ''}<button class="fam-x" style="width:24px;height:24px;font-size:10px;flex:none;margin-left:6px" title="목록에서 지우기" onclick="event.preventDefault();event.stopPropagation();ibRoomHide(this.dataset.r)" data-r="${famEsc(x.room)}">✕</button></label>`).join('') : '<div class="fam-note">아직 카톡 알림이 온 방이 없습니다.</div>'}
        </div>
        <div style="display:flex;gap:6px;margin-top:8px"><input id="ib-room-add" class="fam-in" style="flex:1;margin:0" placeholder="목록에 없는 방: 이름 직접 입력"><button class="fam-btn" onclick="ibRoomAdd()">추가</button></div>
        ${(ibLS('ibRoomHide') || []).length ? `<div class="fam-btns" style="margin-top:6px"><button class="fam-btn" onclick="ibRoomUnhideAll()">숨긴 방 ${(ibLS('ibRoomHide') || []).length}개 다시 보기</button></div>` : ''}
        <div class="fam-note">✕는 목록에서 지우기(받기도 꺼짐)입니다. 폰이 카톡 방 전체 목록을 다른 앱에 주지 않아서, 설연 설치 뒤 알림이 온 방만 나옵니다. 알림을 꺼 둔 방은 받을 수 없으니 받을 방은 알림을 켜 두세요(무음은 괜찮음).</div>`);
    ibRoomFilter();
}
function ibRoomFilter() {
    const q = ibRoomQ.trim().toLowerCase();
    document.querySelectorAll('#ib-room-list .ib-room').forEach(l => { l.style.display = !q || l.dataset.n.includes(q) ? 'flex' : 'none'; });
}
async function ibRoomAdd() {
    const v = (document.getElementById('ib-room-add') || {}).value || ''; if (!v.trim()) return;
    await ibRoomToggle(v.trim(), true); ibRoomsOpen();
}
// 목록에서 지우기: 받기도 끄고 목록에서 숨김 (그 방에서 카톡이 다시 와도 목록에 안 뜸, '숨긴 방 다시 보기'로 복구)
async function ibRoomHide(room) {
    const h = new Set(ibLS('ibRoomHide') || []); h.add(room); ibLS('ibRoomHide', [...h]);
    await ibRoomToggle(room, false); ibRoomsOpen();
}
function ibRoomUnhideAll() { ibLS('ibRoomHide', []); ibRoomsOpen(); }
async function ibRoomToggle(room, on) {
    const N = ibN(); const r = await N.kakaoRooms(); const a = new Set(r.allow || []);
    on ? a.add(room) : a.delete(room); await N.setKakaoRooms({ rooms: [...a] }); famToast(on ? room + ' 받기' : room + ' 안 받기');
}
// ── 문자: 안 받을 번호·발신자 (이 폰에만 저장) ──
// 알림 받을 앱 고르기: 최근 알림을 보낸 앱(이름만 기록) 중에서 체크 — 위챗은 처음부터 켜짐
const IB_SKIP_PKGS = /^(com\.kakao\.talk|com\.samsung\.android\.messaging|com\.google\.android\.apps\.messaging|com\.android\.(mms|messaging|systemui|vending)|com\.seolyeon\.family|android)$/;
async function ibAppsOpen() {
    const N = ibN(); if (!N || !N.msgApps) return;
    const r = await N.msgApps().catch(() => ({})), allow = new Set(r.allow || []), list = (r.seen || []).filter(a => !IB_SKIP_PKGS.test(a.pkg));
    if (!list.some(a => a.pkg === 'com.tencent.mm')) list.unshift({ pkg: 'com.tencent.mm', label: r.wechat || '위챗' });
    allow.forEach(p => { if (!list.some(a => a.pkg === p)) list.push({ pkg: p, label: p }); });
    famSheet(`<div class="fam-h"><b>알림 받을 앱</b><button class="fam-x" onclick="famSheetClose()">✕</button></div>
        <div class="fam-note" style="margin:0 0 8px">체크한 앱의 메시지 알림을 요약·번역하고 일정을 뽑습니다. 본인 화면에만 보입니다. 목록은 최근 알림을 보낸 앱입니다 (회사 메신저가 없으면 메시지가 한 번 온 뒤 다시 여세요).</div>
        ${list.map(a => `<label class="fs-tog"><div><b>${famEsc(a.label || a.pkg)}</b><small>${famEsc(a.pkg)}</small></div><input type="checkbox" ${allow.has(a.pkg) ? 'checked' : ''} onchange="ibN().setMsgApp({pkg:'${famEsc(a.pkg)}',on:this.checked})"></label>`).join('')}`);
}
function ibBlockList() { return ibLS('ibBlock') || []; }
function ibBlocked(s, blk) { const n = (s.number || '').replace(/[^\d]/g, ''); return blk.some(b => { const d = String(b).replace(/[^\d]/g, ''); return (d.length >= 4 && n && n.endsWith(d)) || (s.name && s.name === b) || (s.from && s.from === b); }); }
function ibSendersNote(list) {
    if (!list.length) return;
    const m = new Map((ibLS('ibSenders') || []).map(x => [x.k, x]));
    list.forEach(s => { const k = s.name || s.number || s.from; if (k) m.set(k, { k, number: s.number || '', name: s.name || '', at: Date.now() }); });
    ibLS('ibSenders', [...m.values()].sort((a, b) => b.at - a.at).slice(0, 100));
}
function ibBlockOpen() {
    const blk = new Set(ibBlockList()), snd = ibLS('ibSenders') || [];
    famSheet(`<div class="fam-h"><b>문자: 안 받을 사람</b><button class="fam-x" onclick="famSheetClose();famRenderSettings&&famRenderSettings()">✕</button></div>
        <div class="fam-note" style="margin:0 0 8px">체크한 번호·발신자의 문자는 정리하지 않고 버립니다 (카드 결제 문자는 그대로 받음). 이 폰에만 저장됩니다.</div>
        <input class="fam-in" placeholder="검색" oninput="const q=this.value.toLowerCase();document.querySelectorAll('#ib-blk .ib-room').forEach(l=>l.style.display=!q||l.dataset.n.includes(q)?'flex':'none')" style="margin:0 0 8px">
        <div id="ib-blk" style="max-height:48vh;overflow-y:auto;border:1px solid #e2e8f0;border-radius:12px;padding:4px 10px">
            ${[...new Set([...blk, ...snd.map(x => x.k)])].map(k => { const x = snd.find(y => y.k === k) || {}; return `<label class="fam-chk ib-room" data-n="${famEsc(String(k).toLowerCase())}" style="display:flex"><input type="checkbox" ${blk.has(k) ? 'checked' : ''} data-k="${famEsc(k)}" onchange="ibBlockSet(this.dataset.k,this.checked)"> <span style="flex:1;margin-left:6px">${famEsc(k)}${x.name && x.number ? ` <small style="color:#94a3b8">${famEsc(x.number)}</small>` : ''}</span></label>`; }).join('') || '<div class="fam-note">최근 문자를 보낸 사람이 아직 없습니다.</div>'}
        </div>
        <div style="display:flex;gap:6px;margin-top:8px"><input id="ib-blk-add" class="fam-in" style="flex:1;margin:0" placeholder="번호(뒤 4자리 이상) 또는 이름"><button class="fam-btn" onclick="const v=document.getElementById('ib-blk-add').value.trim();if(v){ibBlockSet(v,true);ibBlockOpen()}">추가</button></div>`);
}
function ibBlockSet(k, on) { const b = new Set(ibBlockList()); on ? b.add(k) : b.delete(k); ibLS('ibBlock', [...b]); famToast(on ? k + ' 안 받기' : k + ' 다시 받기'); }
async function ibAskSms() { try { await ibN().readCardSms({ days: 1, ask: true }); famToast('문자함 읽기를 허용했습니다'); } catch (e) { famToast('문자함 읽기가 허용되지 않았습니다'); } ibStateRefresh(); }
async function ibCheckNow(btn) {
    btn.disabled = true; const t = btn.textContent; btn.textContent = '확인 중…';
    await ibDrain({ days: 7 }); btn.disabled = false; btn.textContent = t;
    famToast(ibItems.length ? '확인 대기 ' + ibItems.length + '건' : '새로 확인할 문자가 없습니다');
}

// ── 시작: 로그인 후 목록 구독, 앱으로 돌아올 때마다 문자 가져오기 ──
(function ibBoot() {
    const start = () => { ibListen(); ibDrain(); ibCleanOld(); setTimeout(ibFixOrphanCancel, 8000); setTimeout(ibMoveCancelDate, 15000); };
    const wait = () => { if (window.firebase && firebase.auth) firebase.auth().onAuthStateChanged(u => { if (u) setTimeout(start, 1500); }); else setTimeout(wait, 1000); };
    window.addEventListener('load', () => setTimeout(wait, 500));
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') { ibDrain(); ibStateRefresh(); } });
    window.addEventListener('load', () => setTimeout(() => { const N = ibN(); if (N && N.addListener) N.addListener('cardQueued', () => ibDrain()); }, 2000));
})();

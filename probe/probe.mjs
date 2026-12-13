import { chromium, devices } from 'playwright';
import fs from 'fs';

const targets = [
  ['meijer', 'https://www.meijer.com/shopping/search.html?text=Coca%20Cola'],
  ['meijer2', 'https://www.meijer.com/shopping/search.html?text=coca%20cola%2024%20pack'],
];
fs.mkdirSync('out', { recursive: true });
const browser = await chromium.launch({ headless: true, args: ['--disable-blink-features=AutomationControlled'] });
const ctx = await browser.newContext({ ...devices['Pixel 7'], locale: 'en-US', timezoneId: 'America/New_York' });
for (const [name, url] of targets) {
  const page = await ctx.newPage();
  const log = [];
  const t0 = Date.now();
  try {
    const resp = await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 60000 });
    log.push(`status ${resp && resp.status()} after ${Date.now() - t0}ms, final url ${page.url()}`);
  } catch (e) { log.push('goto error ' + e); }
  for (let s = 1; s <= 20; s++) {
    await page.waitForTimeout(1000);
    const info = await page.evaluate(() => {
      const as = [...document.querySelectorAll('a[href]')];
      const prod = as.filter(a => /product/i.test(a.href));
      return { anchors: as.length, productish: prod.length, text: (document.body?.innerText || '').length, title: document.title };
    }).catch(e => ({ err: String(e) }));
    log.push(`t+${s}s ${JSON.stringify(info)}`);
  }
  await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight)).catch(() => {});
  await page.waitForTimeout(3000);
  const dump = await page.evaluate(() => {
    const links = [...document.querySelectorAll('a[href]')].map(a => ({ href: a.href, text: (a.innerText || a.getAttribute('aria-label') || '').trim().slice(0, 160) }));
    const clickables = [...document.querySelectorAll('[data-href],[data-url],[onclick],[role=link]')].slice(0, 80).map(e => ({ tag: e.tagName, dataHref: e.getAttribute('data-href') || e.getAttribute('data-url'), role: e.getAttribute('role'), text: (e.innerText || '').trim().slice(0, 120) }));
    const priceEls = [...document.querySelectorAll('body *')].filter(e => e.children.length === 0 && /\$\d/.test(e.textContent || '')).slice(0, 40).map(e => {
      let p = e, chain = [];
      for (let i = 0; i < 6 && p; i++, p = p.parentElement) chain.push(p.tagName + (p.className && typeof p.className === 'string' ? '.' + p.className.split(' ').slice(0, 2).join('.') : '') + (p.getAttribute && p.getAttribute('href') ? `[href=${p.getAttribute('href')}]` : ''));
      return { text: e.textContent.trim().slice(0, 60), chain };
    });
    return { links, clickables, priceEls, ld: [...document.querySelectorAll('script[type="application/ld+json"]')].map(s => s.textContent.slice(0, 3000)), text: (document.body?.innerText || '').slice(0, 8000) };
  }).catch(e => ({ err: String(e) }));
  fs.writeFileSync(`out/${name}-log.txt`, log.join('\n'));
  fs.writeFileSync(`out/${name}-dump.json`, JSON.stringify(dump, null, 1));
  fs.writeFileSync(`out/${name}.html`, await page.content().catch(() => ''));
  await page.screenshot({ path: `out/${name}.png`, fullPage: false }).catch(() => {});
  await page.close();
}
await browser.close();

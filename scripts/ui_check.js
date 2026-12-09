const { chromium } = require('playwright');

const BASE = process.env.BASE || 'https://treasures-gauge-terrorists-arm.trycloudflare.com';
const future = (days) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return d.toISOString().slice(0, 10);
};

(async () => {
  const browser = await chromium.launch({ channel: 'chrome', headless: true });
  const errors = [];
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
  const page = await context.newPage();
  page.on('pageerror', (error) => errors.push(`pageerror: ${error.message}`));
  page.on('console', (message) => {
    if (message.type() !== 'error') return;
    const text = message.text();
    const url = message.location()?.url || '';
    // The Razorpay test-checkout iframe serves assets from razorpay.com and from
    // a temporary localhost port. Neither is an error in this app.
    if (/razorpay\.com/i.test(url)) return;
    try {
      const parsed = new URL(url);
      if (parsed.hostname === 'localhost' && !['4200', '8080'].includes(parsed.port)) return;
    } catch { /* relative or empty location: keep the error */ }
    if (/Refused to get unsafe header|Permissions policy violation: accelerometer/.test(text)) return;
    errors.push(`console: ${text} (${url || 'no url'})`);
  });
  page.setDefaultTimeout(30000);

  const check = async (label, fn) => {
    try {
      await fn();
      console.log(`PASS ${label}`);
    } catch (error) {
      console.log(`FAIL ${label}: ${error.message.split('\n')[0]}`);
      throw error;
    }
  };

  await check('home page loads with listings', async () => {
    await page.goto(BASE + '/', { waitUntil: 'domcontentloaded' });
    await page.locator('h1', { hasText: 'Find a place that feels like' }).waitFor();
    await page.locator('a.home-card').first().waitFor();
  });

  await check('short-term search shows demo stays', async () => {
    await page.selectOption('select[name="stayType"]', 'SHORT_TERM');
    await page.getByText('Demo short stay — Fort Kochi heritage cottage', { exact: true }).first().waitFor();
    const count = await page.locator('a.home-card').count();
    if (count < 5) throw new Error(`only ${count} cards`);
  });

  const checkIn = future(35);
  const checkOut = future(38);

  await check('property page opens from short-term search', async () => {
    await page.locator('a.home-card', { hasText: 'Fort Kochi heritage cottage' }).click();
    await page.waitForURL(/\/property\/29/);
    await page.locator('h1', { hasText: 'Demo short stay — Fort Kochi heritage cottage' }).waitFor();
    await page.getByText(/Short-stay rate: ₹3,200 \/ night/).waitFor();
  });

  await check('login from property returns with dates preserved', async () => {
    await page.fill('#quoteIn', checkIn);
    await page.fill('#quoteOut', checkOut);
    await page.getByRole('link', { name: 'Log in to check availability' }).click();
    await page.waitForURL(/\/login\?returnUrl=/);
    await page.fill('input[name="email"]', 'demo.tenant@rentmove.local');
    await page.fill('input[name="password"]', 'password123');
    await page.locator('form button').click();
    await page.waitForURL(/\/property\/29/);
    if (await page.inputValue('#quoteIn') !== checkIn || await page.inputValue('#quoteOut') !== checkOut)
      throw new Error('dates were not preserved after login');
  });

  await check('quote appears for logged-in tenant', async () => {
    await page.getByRole('button', { name: 'Check availability' }).click();
    await page.getByText(/3 night\(s\) × ₹3,200/).waitFor();
    await page.getByText(/Platform commission \(retained from owner payout\)/).waitFor();
    await page.getByText(/Owner receives/).waitFor();
    await page.getByText(/You pay no service fee on top/).waitFor();
    await page.getByRole('button', { name: 'Pay with Razorpay test checkout' }).waitFor();
  });

  await check('Razorpay test checkout opens', async () => {
    await page.locator('label.terms-check input').check();
    await page.getByRole('button', { name: 'Pay with Razorpay test checkout' }).click();
    await page.getByText(/Opening Razorpay test checkout|Creating Razorpay test order|Processing test payment/).waitFor();
    let opened = false;
    for (let i = 0; i < 30; i++) {
      if (page.frames().some((frame) => /razorpay\.com/.test(frame.url()))) { opened = true; break; }
      await page.waitForTimeout(1000);
    }
    if (!opened) throw new Error('Razorpay checkout iframe did not appear: ' + page.frames().map((f) => f.url()).join(' | '));
    await page.screenshot({ path: require('path').join(require('os').tmpdir(), 'rentmove-razorpay-open.png'), fullPage: false });
  });

  await check('tenant dashboard loads', async () => {
    const tenantPage = await context.newPage();
    await tenantPage.goto(BASE + '/dashboard', { waitUntil: 'domcontentloaded' });
    await tenantPage.locator('h1', { hasText: 'Everything for your rental' }).waitFor();
    await tenantPage.close();
  });

  const ownerContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
  const ownerPage = await ownerContext.newPage();
  ownerPage.on('pageerror', (error) => errors.push(`owner pageerror: ${error.message}`));
  ownerPage.setDefaultTimeout(30000);

  await check('owner login and dashboard load', async () => {
    await ownerPage.goto(BASE + '/login', { waitUntil: 'domcontentloaded' });
    await ownerPage.fill('input[name="email"]', 'demo.owner@rentmove.local');
    await ownerPage.fill('input[name="password"]', 'password123');
    await ownerPage.locator('form button').click();
    await ownerPage.waitForURL(/\/dashboard/);
    await ownerPage.locator('h1', { hasText: 'Your properties, at a glance' }).waitFor();
  });

  await check('owner management pages load', async () => {
    const pages = [
      ['/rentals', 'Agreements'],
      ['/invoices', 'Rent & bills'],
      ['/bills', 'Water, power & upkeep'],
      ['/payments', 'Payment history'],
      ['/messages', 'Messages'],
      ['/premium', 'The full picture of your portfolio.'],
    ];
    for (const [path, heading] of pages) {
      await ownerPage.goto(BASE + path, { waitUntil: 'domcontentloaded' });
      await ownerPage.locator('h1', { hasText: heading }).waitFor();
    }
  });

  await check('premium owner sees analytics and stay payouts', async () => {
    await ownerPage.goto(BASE + '/dashboard', { waitUntil: 'domcontentloaded' });
    await ownerPage.locator('.mini-chart .mini-col').first().waitFor();
    const bars = await ownerPage.locator('.mini-chart .mini-col').count();
    if (bars !== 6) throw new Error(`expected 6 analytics months, got ${bars}`);
    await ownerPage.getByText('Short-stay payouts').waitFor();
    await ownerPage.getByText(/Stay commission/).first().waitFor();
    await ownerPage.getByText(/Stay payouts due/).first().waitFor();
  });

  await check('premium host badge and priority placement on search', async () => {
    await ownerPage.goto(BASE + '/', { waitUntil: 'domcontentloaded' });
    await ownerPage.locator('a.home-card').first().waitFor();
    await ownerPage.locator('.home-premium-badge').first().waitFor();
    const firstCard = await ownerPage.locator('a.home-card').first().innerText();
    if (!/Premium host/.test(firstCard)) throw new Error('first listing is not a premium host');
  });

  await check('public verification page handles a bad code', async () => {
    await ownerPage.goto(BASE + '/verify', { waitUntil: 'domcontentloaded' });
    await ownerPage.locator('h1', { hasText: 'Agreement verification' }).waitFor();
    await ownerPage.fill('.verify-form input', 'RM-NOTAREALCODE1');
    await ownerPage.locator('.verify-form button').click();
    await ownerPage.getByText('No agreement matches that code. Check it against the signed PDF.').waitFor();
  });

  await check('long-term search shows next open start without date fields', async () => {
    const guestContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
    const guestPage = await guestContext.newPage();
    guestPage.setDefaultTimeout(30000);
    await guestPage.goto(BASE + '/', { waitUntil: 'domcontentloaded' });
    await guestPage.selectOption('select[name="stayType"]', 'LONG_TERM');
    await guestPage.getByText(/Next open start:/).first().waitFor();
    if (await guestPage.locator('input[name="startDate"]').count() !== 0) throw new Error('long-term search still shows a start-date field');
    await guestPage.locator('a.home-card').first().waitFor();
    await guestContext.close();
  });

  await browser.close();
  if (errors.length) {
    console.log('BROWSER ERRORS:');
    for (const error of errors) console.log(' - ' + error);
    process.exitCode = 1;
  } else {
    console.log('PASS no browser page errors');
  }
  console.log('UI CHECKS COMPLETE');
})().catch((error) => { console.error(error); process.exit(1); });

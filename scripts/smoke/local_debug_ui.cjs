// Local contract fixtures only. No requests reach a database or production.
const { chromium } = require(process.argv[2] || 'playwright');
const assert = require('node:assert/strict');
(async () => {
  const browser = await chromium.launch({ channel: process.env.I3_UI_CHANNEL || 'msedge' });
  try {
    const context = await browser.newContext();
    let signedIn = true, role = "ORGANIZER", created = null;
    const departments = [1, 2, 3].map(id => ({ id, code: 'D' + id, name: 'Khoa ' + id }));
    await context.route('**/api/**', route => {
      const request = route.request(), path = new URL(request.url()).pathname;
      const send = (json, status = 200) => route.fulfill({ json, status });
      if (path === '/api/auth/me') return signedIn ? send({ id: 7, fullName: 'Organizer', email: 'org@example.test', role, status: 'ACTIVE', mustChangePassword: false, version: 1, organizationUnitId: 1 }) : send({ code: 'UNAUTHENTICATED' }, 401);
      if (path === '/api/admin/users') return send({items:[{id:8,fullName:'Sinh viên',email:'student@example.test',role:'STUDENT',status:'ACTIVE',version:1}],hasNext:false});
      if (path === '/api/auth/csrf') return send({ token: 'contract' });
      if (path === '/api/catalog/departments') return send(departments);
      if (path === '/api/catalog/organization-units') return send([{ id: 1, name: 'Đơn vị' }]);
      if (path === '/api/organizer/events') return send({ items: created ? [created] : [], page: 0, size: 20, hasNext: false });
      if (path === '/api/events' && request.method() === 'POST') {
        created = { ...request.postDataJSON(), id: 10, organizerId: 7, status: 'DRAFT', publishedAt: null, version: 1 };
        return send(created, 201);
      }
      return send([]);
    });
    const page = await context.newPage(), errors = [];
    page.on('pageerror', e => errors.push(e.message));
    await page.goto('http://127.0.0.1:14206/manage');
    await page.getByRole('button', { name: 'Tạo sự kiện', exact: true }).click();
    const all = page.locator('input[name=allDepartments]');
    for (const id of [1, 2, 3]) assert.equal(await page.locator(`input[name=department${id}]`).isChecked(), true);
    await all.uncheck();
    assert.equal(await page.locator('input[name=department1]').isChecked(), false);
    await page.locator('input[name=department1]').check();
    assert.equal(await all.evaluate(e => e.indeterminate), true);
    await all.check();
    for (const id of [1, 2, 3]) assert.equal(await page.locator(`input[name=department${id}]`).isChecked(), true);
    assert.equal(await page.getByText('Năm 5+', { exact: true }).count(), 0);
    await page.getByLabel('Tên sự kiện', { exact: true }).fill('Sự kiện kiểm thử bàn phím');
    await page.getByLabel('Mô tả', { exact: true }).fill('Mô tả kiểm thử biểu mẫu và thời gian.');
    await page.getByLabel('Địa điểm', { exact: true }).fill('Hội trường A');
    const times = [['Mở đăng ký', '08:00'], ['Đóng đăng ký', '09:00'], ['Bắt đầu sự kiện', '10:00'], ['Kết thúc sự kiện', '12:00']];
    for (const [label, time] of times) {
      await page.getByLabel(label + ' – ngày', { exact: true }).fill('01/01/2035');
      await page.getByLabel(label + ' – giờ', { exact: true }).fill(time);
    }
    await page.getByLabel('Bắt đầu sự kiện – giờ', { exact: true }).fill('25:70');
    await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click();
    assert.equal(created, null);
    await page.getByLabel('Bắt đầu sự kiện – giờ', { exact: true }).fill('10:00');
    await all.uncheck();
    await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click();
    await page.getByText('Vui lòng chọn ít nhất một khoa hoặc tất cả các khoa.', { exact: true }).waitFor();
    assert.equal(created, null);
    await all.check();
    await page.getByRole('button', { name: 'Lưu nháp', exact: true }).click();
    await page.getByRole('heading', { name: 'Sự kiện quản lý', exact: true }).waitFor();
    assert.deepEqual(created.departmentIds, []);
    assert.equal(created.startsAt, '2035-01-01T10:00+07:00');
    console.log('PASS faculty select-all, empty selection, years 1–4 and keyboard date/time validation');
    signedIn = false;
    await page.goto('http://127.0.0.1:14206/login');
    await page.getByRole('button', { name: 'Đăng ký tài khoản sinh viên', exact: true }).click();
    assert.deepEqual(await page.getByLabel('Năm học', { exact: true }).locator('option').allTextContents(), ['Năm 1', 'Năm 2', 'Năm 3', 'Năm 4']);
    signedIn = true; role = 'ADMIN';
    await page.goto('http://127.0.0.1:14206/admin/accounts');
    await page.getByRole('cell', { name: /student@example.test/ }).waitFor();
    assert.equal(await page.getByRole('button', { name: /^(Khóa|Mở khóa)$/ }).count(), 0);
    assert.equal(await page.getByRole('columnheader', { name: 'Thao tác', exact: true }).count(), 0);
    console.log('PASS admin account list has no lock or unlock controls');
    assert.deepEqual(errors, []);
    console.log('PASS registration year options are restricted to 1–4');
  } finally { await browser.close(); }
})().catch(e => { console.error(e); process.exitCode = 1; });

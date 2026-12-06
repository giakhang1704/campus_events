// Angular contract checks; API fixtures only, no production or real email.
const { chromium } = require(process.argv[2] || 'playwright');
const assert = require('node:assert/strict');
const base='http://127.0.0.1:14206', clock=Date.now();
const at=n=>new Date(clock+n*60000).toISOString();
const event=(id,minutes,status='PUBLISHED')=>({id,organizerId:7,organizationUnitId:1,title:'Deadline event '+id,description:'Test description',location:'Room A',capacity:10,status,publishedAt:at(-60),version:1,registrationOpensAt:at(-60),registrationClosesAt:at(30),startsAt:at(minutes),endsAt:at(minutes+60),departmentIds:[],studyYears:[]});
(async()=>{
 const browser=await chromium.launch({channel:process.env.I3_UI_CHANNEL||'msedge'});
 const context=await browser.newContext();
 await context.addInitScript(now=>{window.__testNow=now;Date.now=()=>window.__testNow;},clock);
 let role='ORGANIZER', cancels=0, studentCancels=0, cancelledStateRequests=0;
 const events=new Map([[1,event(1,420)],[2,event(2,300)],[3,event(3,420,'CANCELLED')],[4,event(4,360)]]);
 const errors=[];
 await context.route('**/api/**',route=>{
  const request=route.request(),path=new URL(request.url()).pathname;
  const send=(json,status=200)=>route.fulfill({json,status});
  if(path==='/api/auth/me')return send({id:7,fullName:'Test account',email:'test@example.test',role,status:'ACTIVE',mustChangePassword:false,version:1,organizationUnitId:1});
  if(path==='/api/auth/csrf')return send({token:'contract'});
  if(path.includes('/catalog/'))return send([{id:1,name:'Catalog'}]);
  if(path==='/api/organizer/events')return send({items:[...events.values()],hasNext:false,page:0,size:10});
  const match=/^\/api\/events\/(\d+)(.*)$/.exec(path);
  if(match){
   const e=events.get(+match[1]),suffix=match[2];
   if(!suffix)return send(e);
   if(suffix==='/cancel'){
    cancels++;assert.equal(request.method(),'POST');assert.equal(request.postDataJSON().version,e.version);
    const after={...e,status:'CANCELLED',version:2};events.set(e.id,after);return send(after);
   }
   if(suffix==='/registration'){
    if(e.status==='CANCELLED')cancelledStateRequests++;
    return send({eventId:e.id,eligible:true,registrationOpen:true,registeredCount:1,waitingCount:0,availableSeats:9,registration:{id:e.id,eventId:e.id,studentId:7,status:'REGISTERED',version:1,registeredAt:at(-20),cancelledAt:null,waitlistedAt:null}});
   }
   if(suffix==='/attendance')return send({eventId:e.id,registrationId:e.id,registrationStatus:'REGISTERED',attendanceState:'NOT_RECORDED',attendance:null});
   if(suffix==='/registration/cancel'){studentCancels++;return send({code:'CANCELLATION_CLOSED',message:'Chỉ được hủy đăng ký chậm nhất 6 giờ trước khi sự kiện bắt đầu.'},409);}
  }
  errors.push(path);return send([]);
 });
 const page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));
 try{
  await page.goto(base+'/manage');
  const row=id=>page.getByRole('row').filter({hasText:'Deadline event '+id});
  await row(1).getByRole('button',{name:'Hủy sự kiện',exact:true}).waitFor();
  assert.equal(await row(1).getByRole('button',{name:'Chỉnh sửa',exact:true}).isEnabled(),true);
  assert.equal(await row(2).getByRole('button',{name:'Chỉnh sửa',exact:true}).isDisabled(),true);
  assert.equal(await row(2).getByRole('button',{name:'Hủy sự kiện',exact:true}).isDisabled(),true);
  assert.equal(await row(3).getByRole('button',{name:'Hủy sự kiện',exact:true}).count(),0);
  assert.equal(await row(4).getByRole('button',{name:'Hủy sự kiện',exact:true}).isEnabled(),true);
  await row(1).getByRole('button',{name:'Hủy sự kiện',exact:true}).click();
  await page.getByRole('button',{name:'Giữ sự kiện',exact:true}).click();assert.equal(cancels,0);
  await row(1).getByRole('button',{name:'Hủy sự kiện',exact:true}).click();
  await page.getByRole('button',{name:'Xác nhận hủy sự kiện',exact:true}).click();
  await row(1).getByText('Đã hủy',{exact:true}).waitFor();assert.equal(cancels,1);
  console.log('PASS organizer cancellation confirmation, cancelled badge and six-hour controls');
  role='STUDENT';
  await page.goto(base+'/events/1');
  await page.getByText('Sự kiện đã bị người tổ chức hủy.',{exact:false}).waitFor();
  assert.equal(await page.locator('app-registration-panel').count(),0);assert.equal(cancelledStateRequests,0);
  await page.goto(base+'/events/2');
  assert.equal(await page.getByRole('button',{name:'Hủy đăng ký',exact:true}).isDisabled(),true);
  await page.goto(base+'/events/4');
  const cancel=page.getByRole('button',{name:'Hủy đăng ký',exact:true});await cancel.waitFor();
  assert.equal(await cancel.isEnabled(),true);
  await cancel.click();await page.getByRole('button',{name:'Xác nhận hủy',exact:true}).click();
  await page.getByText('Chỉ được hủy đăng ký chậm nhất 6 giờ trước khi sự kiện bắt đầu.',{exact:true}).waitFor();
  assert.equal(studentCancels,1);
  await page.evaluate(()=>window.__testNow+=1);
  await page.waitForFunction(()=>document.querySelector('app-registration-panel button.block.gap-top')?.disabled);
  console.log('PASS cancelled event student view, inclusive cutoff, live deadline and server rejection');
  assert.deepEqual(errors,[]);
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

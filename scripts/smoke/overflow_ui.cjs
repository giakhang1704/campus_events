// Local Angular contracts with long user content; no real database or email.
const { chromium } = require(process.argv[2] || 'playwright');
const assert = require('node:assert/strict');
const base = process.env.I3_DETAIL_UI_BASE_URL || 'http://127.0.0.1:14206';
const long = 'a'.repeat(300);
const at = n => new Date(Date.now() + n*60000).toISOString();
const event = {id:10,organizerId:7,organizationUnitId:1,title:long,description:long,location:long,
 registrationOpensAt:at(-30),registrationClosesAt:at(5),startsAt:at(10),endsAt:at(120),
 capacity:100,status:'PUBLISHED',publishedAt:at(-60),version:1,departmentIds:[],studyYears:[]};
const student = {id:8,fullName:long,email:long+'@example.test',role:'STUDENT',status:'ACTIVE',version:1,studentCode:'2311486',studyYear:4,department:long};
const registration = {id:1,eventId:10,studentId:8,status:'REGISTERED',version:1,eventTitle:long,location:long,startsAt:event.startsAt,endsAt:event.endsAt,registeredAt:at(-20)};
const summary = {eventId:10,title:long,generatedAt:at(0),endsAt:event.endsAt,hasEnded:false,registeredCount:1,waitingCount:0,cancelledCount:0,presentCount:0,notRecordedCount:1,absentCount:null,attendanceRate:0,capacity:100};
(async()=>{
 const browser=await chromium.launch({channel:process.env.I3_UI_CHANNEL||'msedge'});
 const context=await browser.newContext(); let role='ORGANIZER'; const errors=[];
 const list=items=>({items,page:0,size:20,hasNext:false,summary});
 await context.route('**/api/**',route=>{
  const path=new URL(route.request().url()).pathname;
  const send=json=>route.fulfill({json});
  if(path==='/api/auth/me')return send({...student,id:7,role,organizationUnitId:1,mustChangePassword:false});
  if(path==='/api/auth/csrf')return send({token:'contract'});
  if(path==='/api/catalog/departments'||path==='/api/catalog/organization-units')return send([{id:1,name:long,code:'CSE'}]);
  if(path==='/api/admin/users')return send(list([student]));
  if(path==='/api/organizer/events'||path==='/api/events')return send(list([event]));
  if(path==='/api/events/10')return send(event);
  if(path==='/api/me/registrations')return send(list([registration]));
  if(path==='/api/events/10/registration')return send({eventId:10,registration,registrationOpen:true,eligible:true,registeredCount:1,capacity:100,availableSeats:99});
  if(path==='/api/events/10/attendance')return send({eventId:10,registrationId:1,registrationStatus:'REGISTERED',attendanceState:'NOT_RECORDED',attendance:null});
  if(path.endsWith('/registrations'))return send(list([{...student,...registration,fullName:long,email:student.email,department:long,studyYear:4}]));
  if(path.endsWith('/attendance/session'))return send(null);
  if(path.endsWith('/attendance'))return send(list([{registrationId:1,registrationVersion:1,studentId:8,studentCode:'2311486',fullName:long,email:student.email,department:long,studyYear:4,registrationStatus:'REGISTERED',result:'NOT_RECORDED',attendanceState:'NOT_RECORDED',method:'SYSTEM',recordedAt:null,attendanceVersion:1}]));
  if(path.endsWith('/report'))return send(summary);
  errors.push('Unexpected '+path);return send([]);
 });
 const page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));
 try{
  for(const width of [1440,390]){
   await page.setViewportSize({width,height:900});
   for(const [r,paths] of [['ORGANIZER',['/manage','/participants?event=10','/attendance?event=10','/reports?event=10']],['STUDENT',['/events','/events/10','/my-events','/scan']],['ADMIN',['/admin/accounts']]]){
    role=r;
    for(const path of paths){
     await page.goto(base+path);await page.locator('main').waitFor();
     if(path!=='/scan') await page.locator('main').getByText(long,{exact:true}).first().waitFor();
     await page.waitForTimeout(100);
     const overflowing=await page.evaluate(()=>{
      const failures=[];
      if(document.documentElement.scrollWidth>innerWidth+2)failures.push('page: '+[...document.querySelectorAll('body *')].filter(el=>el.getBoundingClientRect().right>innerWidth+2&&!el.closest('.table-scroll,.table-wrap')).slice(0,12).map(el=>el.tagName+'.'+el.className).join(', '));
      for(const el of document.querySelectorAll('h1,h2,h3,p,.person-text strong,.person-text small,.notice,.card-unit,.publish-desc')){
       if(el.textContent.includes('a'.repeat(100))&&el.clientWidth>0&&el.scrollWidth>el.clientWidth+2)failures.push(el.className||el.tagName);
      }
      return failures;
     });
     assert.deepEqual(overflowing,[],`${width} ${r} ${path}`);
    }
   }
   console.log(`PASS long text: 9 screens at ${width}px, no page or content overflow`);
  }
  assert.deepEqual(errors,[]);
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});

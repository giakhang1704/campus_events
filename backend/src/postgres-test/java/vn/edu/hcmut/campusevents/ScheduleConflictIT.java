package vn.edu.hcmut.campusevents;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.edu.hcmut.campusevents.exception.ApiException;
import vn.edu.hcmut.campusevents.model.*;
import vn.edu.hcmut.campusevents.security.AuthPrincipal;
import vn.edu.hcmut.campusevents.service.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real service transactions, row/advisory locks and SQL on an isolated PostgreSQL. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScheduleConflictIT {
    private EmbeddedPostgres pg;
    private ConfigurableApplicationContext app;
    private JdbcTemplate jdbc;
    private IEventService events;
    private IRegistrationService registrations;
    private AuthPrincipal organizer;
    private final Map<Long,String> tokens=new HashMap<>();
    private long department, unit;
    private final OffsetDateTime start = OffsetDateTime.now(ZoneOffset.UTC).plusDays(2).withNano(0);

    @BeforeAll void startDatabase() throws Exception {
        pg = EmbeddedPostgres.builder().setPort(0).setServerConfig("listen_addresses", "127.0.0.1").start();
        app = new SpringApplicationBuilder(CampusEventsApplication.class).run(
                "--server.port=0", "--spring.datasource.url="+pg.getJdbcUrl("postgres", "postgres"),
                "--spring.datasource.username=postgres", "--spring.datasource.password=postgres",
                "--campus.dev-seed.enabled=false", "--campus.bootstrap.enabled=false", "--campus.mail.enabled=false");
        jdbc = app.getBean(JdbcTemplate.class);
        events = app.getBean(IEventService.class);
        registrations = app.getBean(IRegistrationService.class);
        department = jdbc.queryForObject("SELECT min(id) FROM campus.departments", Long.class);
        unit = jdbc.queryForObject("INSERT INTO campus.organization_units(name) VALUES('Schedule test') RETURNING id", Long.class);
        organizer = account("ORGANIZER");
    }

    @AfterAll void closeDatabase() throws Exception {
        if(app!=null) app.close();
        if(pg!=null) pg.close();
    }

    private AuthPrincipal account(String role) {
        String suffix = UUID.randomUUID().toString();
        long id = jdbc.queryForObject("INSERT INTO campus.users(full_name,email,password_hash,role,organization_unit_id) VALUES('Schedule test',?,'unused',?,?) RETURNING id",
                Long.class, suffix+"@example.test", role, role.equals("ORGANIZER")?unit:null);
        if(role.equals("STUDENT")) jdbc.update("INSERT INTO campus.student_profiles(user_id,student_code,department_id,study_year) VALUES(?,?,?,2)",id,suffix.substring(0,20).toUpperCase(Locale.ROOT),department);
        long session = jdbc.queryForObject("INSERT INTO campus.auth_sessions(user_id,token_hash,auth_version,expires_at) VALUES(?,?,1,clock_timestamp()+interval '8 hours') RETURNING id",Long.class,id,vn.edu.hcmut.campusevents.security.SessionTokenManager.digest(suffix));
        tokens.put(id,suffix);
        return new AuthPrincipal(id,session,role,false);
    }

    private Event event(int offset, int capacity) {
        var starts = start.plusMinutes(offset);
        var content = new EventContent("Schedule test", "Description", "Room A", unit,
                OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1),starts.minusMinutes(30),starts,starts.plusHours(1),
                capacity,List.of(),List.of(),null);
        var draft = events.create(organizer,content);
        return events.publish(organizer,draft.id(),draft.version());
    }

    private EventContent change(Event event, OffsetDateTime begins, OffsetDateTime ends, int capacity) {
        return new EventContent(event.title(),event.description(),event.location(),event.organizationUnitId(),
                event.registrationOpensAt(),event.registrationClosesAt().isAfter(begins)?begins.minusMinutes(1):event.registrationClosesAt(),begins,ends,capacity,
                event.departmentIds(),event.studyYears(),event.version());
    }

    @Test void rejectsOverlapButAllowsAdjacentTimesAndIdempotentRegistration() {
        var student=account("STUDENT");var a=event(0,2);var b=event(30,2);var adjacent=event(60,2);
        var first=registrations.register(student,a.id()).registration();
        assertFalse(registrations.register(student,a.id()).changed());
        var error=assertThrows(ApiException.class,()->registrations.register(student,b.id()));
        assertEquals(409,error.status);assertEquals("SCHEDULE_CONFLICT",error.code);
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM campus.registrations WHERE event_id=?",Integer.class,b.id()));
        var next=registrations.register(student,adjacent.id()).registration();
        assertEquals("REGISTERED",next.status());
        registrations.cancel(student,a.id(),first.version());
        registrations.cancel(student,adjacent.id(),next.version());
        assertEquals("REGISTERED",registrations.register(student,b.id()).registration().status());
        assertEquals("SCHEDULE_CONFLICT",assertThrows(ApiException.class,()->registrations.register(student,a.id())).code);
        assertEquals("CANCELLED",registrations.state(student,a.id()).registration().status());
    }

    @Test void detectsContainingContainedAndIdenticalIntervals() {
        var student=account("STUDENT");var a=event(0,2);
        registrations.register(student,a.id());
        for(int offset:new int[]{-30,0,30}) {
            var b=event(offset,2);
            assertEquals("SCHEDULE_CONFLICT",assertThrows(ApiException.class,()->registrations.register(student,b.id())).code);
        }
        var b=event(0,2);
        b=events.update(organizer,b.id(),change(b,start.minusMinutes(15),start.plusMinutes(75),2));
        long outer=b.id();assertThrows(ApiException.class,()->registrations.register(student,outer));
        var c=event(0,2);
        c=events.update(organizer,c.id(),change(c,start.plusMinutes(15),start.plusMinutes(45),2));
        long inner=c.id();assertThrows(ApiException.class,()->registrations.register(student,inner));
    }

    @Test void waitlistDoesNotReserveTimeAndPromotionSkipsConflictWithoutLosingPriority() {
        var holder=account("STUDENT");var waiting=account("STUDENT");var next=account("STUDENT");
        var a=event(0,1);var b=event(30,2);
        var held=registrations.register(holder,a.id()).registration();
        assertEquals("WAITLISTED",registrations.register(waiting,a.id()).registration().status());
        var other=registrations.register(waiting,b.id()).registration();
        assertEquals("WAITLISTED",registrations.register(next,a.id()).registration().status());
        registrations.cancel(holder,a.id(),held.version());
        assertEquals("WAITLISTED",registrations.state(waiting,a.id()).registration().status());
        assertEquals("REGISTERED",registrations.state(next,a.id()).registration().status());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM campus.registration_history h JOIN campus.registrations r ON r.id=h.registration_id WHERE r.event_id=? AND r.student_id=? AND h.action='SKIP' AND h.reason LIKE 'Schedule conflict%'",Integer.class,a.id(),waiting.userId()));
        registrations.cancel(waiting,b.id(),other.version());
        events.update(organizer,a.id(),change(a,a.startsAt(),a.endsAt(),2));
        assertEquals("REGISTERED",registrations.state(waiting,a.id()).registration().status());
    }

    @Test void organizerCannotRescheduleRegisteredStudentsIntoConflicts() {
        var student=account("STUDENT");var a=event(0,2);var b=event(120,2);
        registrations.register(student,a.id());registrations.register(student,b.id());
        assertEquals("PARTICIPANT_SCHEDULE_CONFLICT",assertThrows(ApiException.class,
                ()->events.update(organizer,a.id(),change(a,start,start.plusHours(3),2))).code);
        assertEquals(a.endsAt().toInstant(),events.getOwned(organizer,a.id()).endsAt().toInstant());
        assertNotNull(events.update(organizer,a.id(),change(a,a.startsAt(),a.endsAt(),3)));
    }

    @Test void organizerCancellationCancelsAllAdmissionsAndNotifiesOnce() {
        var student=account("STUDENT");var waiting=account("STUDENT");var a=event(0,1);
        registrations.register(student,a.id());registrations.register(waiting,a.id());
        var cancelled=events.cancel(organizer,a.id(),a.version());
        assertEquals(EventStatus.CANCELLED,cancelled.status());
        assertEquals(EventStatus.CANCELLED,events.getPublished(a.id()).status());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM campus.registrations WHERE event_id=? AND status<>'CANCELLED'",Integer.class,a.id()));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM campus.email_outbox WHERE event_id=? AND kind='EVENT_CANCELLED'",Integer.class,a.id()));
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM campus.registration_history h JOIN campus.registrations r ON r.id=h.registration_id WHERE r.event_id=? AND h.action='CANCEL'",Integer.class,a.id()));
        assertEquals(cancelled.version(),events.cancel(organizer,a.id(),a.version()).version());
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM campus.email_outbox WHERE event_id=? AND kind='EVENT_CANCELLED'",Integer.class,a.id()));
        assertEquals(404,assertThrows(ApiException.class,()->registrations.register(student,a.id())).status);
        assertEquals("EVENT_CANCELLED",assertThrows(ApiException.class,()->events.publish(organizer,a.id(),cancelled.version())).code);
        assertEquals("EVENT_CANCELLED",assertThrows(ApiException.class,()->events.update(organizer,a.id(),change(cancelled,a.startsAt(),a.endsAt(),2))).code);
        assertThrows(ApiException.class,()->app.getBean(IAttendanceService.class).open(organizer,a.id(),10));
        assertEquals("REGISTERED",registrations.register(student,event(30,2).id()).registration().status());
        assertFalse(events.listPublished("Schedule test",0,100).items().stream().anyMatch(e->e.id()==a.id()));
        assertFalse(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM campus.email_outbox o JOIN campus.registrations r ON r.id=o.registration_id WHERE o.event_id=? AND o.kind='EVENT_CANCELLED' AND r.version<>(o.payload->>'registrationVersion')::int)",Boolean.class,a.id()));
    }

    @Test void cancellationRequiresOwnershipAndCurrentVersion() {
        var a=event(0,2);var other=account("ORGANIZER");
        assertEquals(404,assertThrows(ApiException.class,()->events.cancel(other,a.id(),a.version())).status);
        assertEquals("VERSION_CONFLICT",assertThrows(ApiException.class,()->events.cancel(organizer,a.id(),a.version()+1)).code);
        assertEquals(EventStatus.PUBLISHED,events.getOwned(organizer,a.id()).status());
    }

    @Test void sixHourDeadlineBlocksStudentCancellationOrganizerEditAndCancellation() {
        var student=account("STUDENT");var a=event(0,2);
        var registration=registrations.register(student,a.id()).registration();
        jdbc.update("UPDATE campus.events SET registration_closes_at=clock_timestamp()+interval '1 hour',starts_at=clock_timestamp()+interval '5 hours',ends_at=clock_timestamp()+interval '7 hours' WHERE id=?",a.id());
        assertEquals("CANCELLATION_CLOSED",assertThrows(ApiException.class,()->registrations.cancel(student,a.id(),registration.version())).code);
        assertEquals("EVENT_CHANGE_CLOSED",assertThrows(ApiException.class,()->events.cancel(organizer,a.id(),a.version())).code);
        assertEquals("EVENT_CHANGE_CLOSED",assertThrows(ApiException.class,()->events.update(organizer,a.id(),change(a,start.plusDays(1),start.plusDays(1).plusHours(1),2))).code);
        assertEquals(EventStatus.PUBLISHED,events.getOwned(organizer,a.id()).status());
    }

    @Test void movingStartInsideSixHoursIsRejectedEvenWhenOriginalTimeIsFarAway() {
        var a=event(0,2);
        var begins=OffsetDateTime.now(ZoneOffset.UTC).plusHours(5);
        assertEquals("EVENT_CHANGE_CLOSED",assertThrows(ApiException.class,()->events.update(organizer,a.id(),change(a,begins,begins.plusHours(1),2))).code);
    }

    @Test void notificationFailureRollsBackEventAndRegistrationCancellation() {
        var a=event(0,2);var student=account("STUDENT");registrations.register(student,a.id());
        jdbc.execute("CREATE FUNCTION campus.fail_cancel_mail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'cancel mail test'; END $$");
        jdbc.execute("CREATE TRIGGER fail_cancel_mail BEFORE INSERT ON campus.email_outbox FOR EACH ROW WHEN(NEW.kind='EVENT_CANCELLED') EXECUTE FUNCTION campus.fail_cancel_mail()");
        try { assertThrows(Exception.class,()->events.cancel(organizer,a.id(),a.version())); }
        finally { jdbc.execute("DROP TRIGGER fail_cancel_mail ON campus.email_outbox");jdbc.execute("DROP FUNCTION campus.fail_cancel_mail()"); }
        assertEquals(EventStatus.PUBLISHED,events.getOwned(organizer,a.id()).status());
        assertEquals("REGISTERED",registrations.state(student,a.id()).registration().status());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM campus.email_outbox WHERE event_id=? AND kind='EVENT_CANCELLED'",Integer.class,a.id()));
    }

    @Test void concurrentCancellationAndRegistrationCannotLeaveActiveBooking() throws Exception {
        var a=event(0,2);var student=account("STUDENT");
        race(()->outcome(()->events.cancel(organizer,a.id(),a.version())),()->outcome(()->registrations.register(student,a.id())));
        assertEquals(EventStatus.CANCELLED,events.getOwned(organizer,a.id()).status());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM campus.registrations WHERE event_id=? AND status IN ('REGISTERED','WAITLISTED')",Integer.class,a.id()));
    }

    private java.net.http.HttpResponse<String> cancelHttp(AuthPrincipal actor, Event event, int version, boolean csrf) throws Exception {
        var client=java.net.http.HttpClient.newHttpClient();
        String base="http://127.0.0.1:"+((org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext)app).getWebServer().getPort()+"/api";
        String cookie="CAMPUS_SESSION="+tokens.get(actor.userId());
        var builder=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/events/"+event.id()+"/cancel"));
        if(csrf) {
            var tokenResponse=client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/auth/csrf")).header("Cookie",cookie).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
            String token=new com.fasterxml.jackson.databind.ObjectMapper().readTree(tokenResponse.body()).path("token").asText();
            cookie+="; XSRF-TOKEN="+token;
            builder.header("X-XSRF-TOKEN",token);
        }
        return client.send(builder.header("Cookie",cookie).header("Content-Type","application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"version\":"+version+"}")).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    @Test void cancellationHttpEnforcesRoleOwnershipCsrfAndVersion() throws Exception {
        var event=event(0,2);var student=account("STUDENT");var other=account("ORGANIZER");
        assertEquals(403,cancelHttp(student,event,event.version(),true).statusCode());
        assertEquals(404,cancelHttp(other,event,event.version(),true).statusCode());
        assertEquals(403,cancelHttp(organizer,event,event.version(),false).statusCode());
        assertEquals(409,cancelHttp(organizer,event,event.version()+1,true).statusCode());
        var cancelled=cancelHttp(organizer,event,event.version(),true);
        assertEquals(200,cancelled.statusCode(),cancelled.body());
        assertTrue(cancelled.body().contains("CANCELLED"));
        assertEquals(200,cancelHttp(organizer,event,event.version(),true).statusCode());
    }

    private List<String> race(Callable<String> a, Callable<String> b) throws Exception {
        var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try {
            var first=pool.submit(()->{gate.await();return a.call();});
            var second=pool.submit(()->{gate.await();return b.call();});gate.countDown();
            return List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
    }

    private String outcome(Runnable write) {
        try {write.run();return "OK";} catch(ApiException error){return error.code;}
    }

    @Test void simultaneousBookingsForDifferentEventsCannotBothSucceed() throws Exception {
        var student=account("STUDENT");var a=event(0,2);var b=event(30,2);
        var results=race(()->outcome(()->registrations.register(student,a.id())),()->outcome(()->registrations.register(student,b.id())));
        assertEquals(1,Collections.frequency(results,"OK"));assertEquals(1,Collections.frequency(results,"SCHEDULE_CONFLICT"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM campus.registrations WHERE student_id=? AND status='REGISTERED'",Integer.class,student.userId()));
    }

    @Test void concurrentPromotionAndAnotherBookingCannotBothReserveTime() throws Exception {
        var holder=account("STUDENT");var student=account("STUDENT");var a=event(0,1);var b=event(30,2);
        var held=registrations.register(holder,a.id()).registration();
        assertEquals("WAITLISTED",registrations.register(student,a.id()).registration().status());
        race(()->outcome(()->registrations.cancel(holder,a.id(),held.version())),
                ()->outcome(()->registrations.register(student,b.id())));
        assertEquals("CANCELLED",registrations.state(holder,a.id()).registration().status());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM campus.registrations WHERE student_id=? AND status='REGISTERED'",Integer.class,student.userId()));
    }

    @Test void concurrentRescheduleAndAdmissionCannotIntroduceOverlap() throws Exception {
        var student=account("STUDENT");var a=event(0,2);var b=event(120,2);
        registrations.register(student,a.id());
        var results=race(()->outcome(()->events.update(organizer,b.id(),change(b,start.plusMinutes(30),start.plusMinutes(90),2))),
                ()->outcome(()->registrations.register(student,b.id())));
        assertEquals(1,Collections.frequency(results,"OK"));
        assertTrue(results.contains("SCHEDULE_CONFLICT")||results.contains("PARTICIPANT_SCHEDULE_CONFLICT"));
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM campus.registrations r JOIN campus.registrations q ON q.student_id=r.student_id AND q.event_id>r.event_id JOIN campus.events e ON e.id=r.event_id JOIN campus.events f ON f.id=q.event_id WHERE r.student_id=? AND r.status='REGISTERED' AND q.status='REGISTERED' AND e.starts_at<f.ends_at AND f.starts_at<e.ends_at",Integer.class,student.userId()));
    }
}

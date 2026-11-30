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
        long session = jdbc.queryForObject("INSERT INTO campus.auth_sessions(user_id,token_hash,auth_version,expires_at) VALUES(?,?,1,clock_timestamp()+interval '8 hours') RETURNING id",Long.class,id,suffix);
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

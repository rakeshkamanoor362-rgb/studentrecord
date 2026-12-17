//DEPS org.springframework.boot:spring-boot-starter-web:3.3.5
//JAVA 21
// Run with JBang:  jbang StudentRecords.java    then open http://localhost:8080
package com.example.students;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@SpringBootApplication(scanBasePackages = "com.example.students.nothing")
@Import({StudentRecords.StudentService.class, StudentRecords.StudentController.class,
         StudentRecords.ApiErrors.class, StudentRecords.PageController.class})
public class StudentRecords {

    public static void main(String[] args) {
        SpringApplication.run(StudentRecords.class, args);
    }

    /* =====================================================================
     *  DOMAIN
     * ===================================================================== */

    public record Student(long id, String name, int age, String course, double grade) {}

    public record StudentRequest(String name, int age, String course, double grade) {}

    public record Stats(int total, double average, int passRate, int courses,
                        String topName, double topGrade) {}

    /* =====================================================================
     *  SERVICE (thread-safe in-memory store)
     * ===================================================================== */

    @Service
    public static class StudentService {

        private final Map<Long, Student> store = new ConcurrentHashMap<>();
        private final AtomicLong nextId = new AtomicLong(1);

        public StudentService() {
            create(new StudentRequest("Asha Rao", 20, "Computer Science", 88.5));
            create(new StudentRequest("Rahul Verma", 21, "Mechanical Engineering", 72));
            create(new StudentRequest("Priya Nair", 19, "Electronics", 94));
            create(new StudentRequest("Vikram Singh", 22, "Computer Science", 58.5));
        }

        public List<Student> list(String search, String course, String sort, String dir) {
            String q = search == null ? "" : search.trim().toLowerCase();
            String c = course == null ? "" : course.trim();

            Comparator<Student> order = switch (sort == null ? "id" : sort) {
                case "name" -> Comparator.comparing(Student::name, String.CASE_INSENSITIVE_ORDER);
                case "age" -> Comparator.comparingInt(Student::age);
                case "course" -> Comparator.comparing(Student::course, String.CASE_INSENSITIVE_ORDER);
                case "grade" -> Comparator.comparingDouble(Student::grade);
                default -> Comparator.comparingLong(Student::id);
            };
            if ("desc".equalsIgnoreCase(dir)) order = order.reversed();

            return store.values().stream()
                    .filter(s -> c.isEmpty() || s.course().equals(c))
                    .filter(s -> q.isEmpty()
                            || s.name().toLowerCase().contains(q)
                            || s.course().toLowerCase().contains(q)
                            || String.valueOf(s.id()).equals(q))
                    .sorted(order)
                    .toList();
        }

        public Student get(long id) {
            return Optional.ofNullable(store.get(id))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found"));
        }

        public Student create(StudentRequest r) {
            validate(r);
            long id = nextId.getAndIncrement();
            Student s = new Student(id, r.name().trim(), r.age(), r.course().trim(), round1(r.grade()));
            store.put(id, s);
            return s;
        }

        public Student update(long id, StudentRequest r) {
            get(id);
            validate(r);
            Student s = new Student(id, r.name().trim(), r.age(), r.course().trim(), round1(r.grade()));
            store.put(id, s);
            return s;
        }

        public void delete(long id) {
            if (store.remove(id) == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found");
            }
        }

        public List<String> courses() {
            return store.values().stream()
                    .map(Student::course)
                    .distinct()
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        }

        public Stats stats() {
            List<Student> all = List.copyOf(store.values());
            int total = all.size();
            double avg = all.stream().mapToDouble(Student::grade).average().orElse(0);
            long passed = all.stream().filter(s -> s.grade() >= 60).count();
            int passRate = total == 0 ? 0 : (int) Math.round(passed * 100.0 / total);
            int courseCount = (int) all.stream().map(Student::course).distinct().count();
            Optional<Student> top = all.stream().max(Comparator.comparingDouble(Student::grade));

            return new Stats(total, round1(avg), passRate, courseCount,
                    top.map(Student::name).orElse("-"),
                    top.map(Student::grade).orElse(0.0));
        }

        private void validate(StudentRequest r) {
            if (r.name() == null || r.name().isBlank()) throw new IllegalArgumentException("Name is required.");
            if (r.age() < 1 || r.age() > 150) throw new IllegalArgumentException("Age must be between 1 and 150.");
            if (r.course() == null || r.course().isBlank()) throw new IllegalArgumentException("Course is required.");
            if (r.grade() < 0 || r.grade() > 100) throw new IllegalArgumentException("Grade must be between 0 and 100.");
        }

        private double round1(double value) {
            return Math.round(value * 10) / 10.0;
        }
    }

    /* =====================================================================
     *  REST API
     * ===================================================================== */

    @RestController
    @RequestMapping("/api")
    public static class StudentController {

        private final StudentService service;

        public StudentController(StudentService service) {
            this.service = service;
        }

        @GetMapping("/students")
        public List<Student> list(@RequestParam(required = false) String search,
                                  @RequestParam(required = false) String course,
                                  @RequestParam(defaultValue = "id") String sort,
                                  @RequestParam(defaultValue = "asc") String dir) {
            return service.list(search, course, sort, dir);
        }

        @GetMapping("/students/{id}")
        public Student get(@PathVariable long id) {
            return service.get(id);
        }

        @PostMapping("/students")
        @ResponseStatus(HttpStatus.CREATED)
        public Student create(@RequestBody StudentRequest request) {
            return service.create(request);
        }

        @PutMapping("/students/{id}")
        public Student update(@PathVariable long id, @RequestBody StudentRequest request) {
            return service.update(id, request);
        }

        @DeleteMapping("/students/{id}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void delete(@PathVariable long id) {
            service.delete(id);
        }

        @GetMapping("/courses")
        public List<String> courses() {
            return service.courses();
        }

        @GetMapping("/stats")
        public Stats stats() {
            return service.stats();
        }
    }

    @RestControllerAdvice
    public static class ApiErrors {

        @ExceptionHandler(IllegalArgumentException.class)
        public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }

        @ExceptionHandler(ResponseStatusException.class)
        public ResponseEntity<Map<String, String>> status(ResponseStatusException ex) {
            return ResponseEntity.status(ex.getStatusCode())
                    .body(Map.of("error", String.valueOf(ex.getReason())));
        }
    }

    @RestController
    public static class PageController {

        @GetMapping(value = "/", produces = MediaType.TEXT_HTML_VALUE)
        public String index() {
            return PAGE;
        }
    }

    /* =====================================================================
     *  FRONTEND (HTML + CSS + JavaScript)
     * ===================================================================== */

    static final String PAGE = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Registry — Student Records</title>
<style>
  :root {
    --paper: #f6f4ee;
    --card: #fffdf8;
    --ink: #1c1a16;
    --ink-soft: #5e5a50;
    --line: #e4dfd2;
    --green: #1f6a58;
    --green-soft: #dcebe5;
    --amber: #9a6410;
    --amber-soft: #f7ecd4;
    --red: #a33a2c;
    --red-soft: #f6e0dc;
    --side: #1c2b26;
    --side-ink: #d7e5df;
    --side-muted: #8aa39a;
  }
  [data-theme="dark"] {
    --paper: #121614;
    --card: #1a1f1c;
    --ink: #e8e6df;
    --ink-soft: #9ea59f;
    --line: #2a322e;
    --green: #6fc2a8;
    --green-soft: #1c332b;
    --amber: #e0b56a;
    --amber-soft: #33291a;
    --red: #e88a7a;
    --red-soft: #3a211d;
    --side: #0c0f0d;
    --side-ink: #cfd9d3;
    --side-muted: #6d7c74;
  }

  * { box-sizing: border-box; }
  [hidden] { display: none !important; }
  body {
    margin: 0; background: var(--paper); color: var(--ink);
    font-family: "Segoe UI", system-ui, -apple-system, Roboto, Arial, sans-serif;
    font-size: 15px; line-height: 1.5; min-height: 100vh;
    display: grid; grid-template-columns: 240px 1fr;
  }
  button, input, select { font: inherit; color: inherit; }
  :focus-visible { outline: 2px solid var(--green); outline-offset: 2px; }

  /* Sidebar */
  aside {
    background: var(--side); color: var(--side-ink); padding: 28px 20px;
    position: sticky; top: 0; height: 100vh; display: flex; flex-direction: column; gap: 28px;
  }
  .logo { font-family: Georgia, "Times New Roman", serif; font-size: 22px; letter-spacing: 0.01em; }
  .logo span { color: #8fd3b9; }
  .side-label { font-size: 11px; text-transform: uppercase; letter-spacing: 0.12em; color: var(--side-muted); margin-bottom: 10px; }
  .course-btn {
    display: flex; justify-content: space-between; width: 100%; text-align: left;
    background: none; border: 0; padding: 8px 10px; border-radius: 6px; cursor: pointer;
    color: var(--side-ink); font-size: 14px;
  }
  .course-btn:hover { background: rgba(255,255,255,0.06); }
  .course-btn[aria-current="true"] { background: rgba(143,211,185,0.16); color: #fff; }
  .course-btn small { color: var(--side-muted); }
  .side-foot { margin-top: auto; font-size: 12px; color: var(--side-muted); }

  /* Main */
  main { padding: 36px 44px 64px; max-width: 1100px; width: 100%; }
  .top { display: flex; justify-content: space-between; align-items: flex-end; gap: 16px; flex-wrap: wrap; margin-bottom: 26px; }
  h1 { font-family: Georgia, "Times New Roman", serif; font-weight: 400; font-size: 34px; margin: 0; letter-spacing: -0.01em; }
  .lede { color: var(--ink-soft); margin: 6px 0 0; }

  .btn {
    height: 40px; padding: 0 18px; border-radius: 999px; border: 1px solid var(--ink);
    background: transparent; cursor: pointer; font-weight: 600; white-space: nowrap;
  }
  .btn:hover { background: var(--ink); color: var(--paper); }
  .btn.solid { background: var(--ink); color: var(--paper); }
  .btn.solid:hover { opacity: 0.85; }
  .btn.quiet { border-color: transparent; color: var(--ink-soft); padding: 0 10px; }
  .btn.quiet:hover { background: var(--green-soft); color: var(--ink); }
  .btn.danger:hover { background: var(--red); border-color: var(--red); color: #fff; }
  .btn.small { height: 32px; font-size: 13px; padding: 0 12px; }

  /* Stats strip */
  .strip {
    display: grid; grid-template-columns: repeat(4, 1fr); background: var(--card);
    border: 1px solid var(--line); border-radius: 16px; margin-bottom: 28px; overflow: hidden;
  }
  .strip > div { padding: 18px 22px; }
  .strip > div + div { border-left: 1px solid var(--line); }
  .strip .k { font-size: 12px; text-transform: uppercase; letter-spacing: 0.08em; color: var(--ink-soft); }
  .strip .v { font-family: Georgia, serif; font-size: 30px; margin-top: 4px; font-variant-numeric: tabular-nums; }
  .strip .v.text { font-size: 19px; margin-top: 10px; font-family: inherit; font-weight: 600; }
  .strip .n { font-size: 13px; color: var(--ink-soft); }

  /* Toolbar */
  .toolbar { display: flex; gap: 10px; margin-bottom: 18px; flex-wrap: wrap; }
  .search {
    flex: 1; min-width: 220px; height: 42px; border-radius: 999px; border: 1px solid var(--line);
    background: var(--card); padding: 0 18px; outline: none;
  }
  .search:focus { border-color: var(--green); }
  .select {
    height: 42px; border-radius: 999px; border: 1px solid var(--line); background: var(--card);
    padding: 0 16px; cursor: pointer; outline: none;
  }

  /* Student list */
  .list { display: grid; gap: 10px; }
  .row {
    display: grid; grid-template-columns: 52px 1.6fr 1fr 1.2fr 1.4fr auto; gap: 16px; align-items: center;
    background: var(--card); border: 1px solid var(--line); border-radius: 14px; padding: 14px 18px;
    transition: transform 0.15s, box-shadow 0.15s;
  }
  .row:hover { transform: translateY(-1px); box-shadow: 0 6px 18px rgba(0,0,0,0.06); }
  .avatar {
    width: 44px; height: 44px; border-radius: 50%; display: grid; place-items: center;
    color: #fff; font-weight: 700; font-size: 15px;
  }
  .who .name { font-weight: 600; }
  .who .meta { font-size: 13px; color: var(--ink-soft); }
  .course { font-size: 14px; color: var(--ink-soft); }
  .grade-wrap { display: flex; align-items: center; gap: 12px; }
  .grade-num { font-family: Georgia, serif; font-size: 20px; min-width: 56px; font-variant-numeric: tabular-nums; }
  .bar { flex: 1; height: 6px; background: var(--line); border-radius: 99px; overflow: hidden; }
  .bar i { display: block; height: 100%; background: var(--green); border-radius: 99px; }
  .tag {
    display: inline-block; min-width: 30px; text-align: center; padding: 2px 8px; border-radius: 999px;
    font-size: 12px; font-weight: 700; margin-left: 8px;
  }
  .tag.A, .tag.B { background: var(--green-soft); color: var(--green); }
  .tag.C { background: var(--line); color: var(--ink); }
  .tag.D { background: var(--amber-soft); color: var(--amber); }
  .tag.F { background: var(--red-soft); color: var(--red); }
  .row-actions { display: flex; gap: 2px; }
  .bar.low i { background: var(--red); }
  .bar.mid i { background: var(--amber); }

  .empty {
    text-align: center; padding: 60px 20px; color: var(--ink-soft);
    background: var(--card); border: 1px dashed var(--line); border-radius: 14px;
  }
  .count { font-size: 13px; color: var(--ink-soft); margin-top: 16px; }

  /* Dialogs */
  dialog {
    border: 0; border-radius: 18px; background: var(--card); color: var(--ink);
    padding: 0; width: min(460px, calc(100vw - 32px)); box-shadow: 0 30px 80px rgba(0,0,0,0.3);
  }
  dialog::backdrop { background: rgba(20, 24, 22, 0.5); }
  .dlg { padding: 28px; }
  .dlg h2 { font-family: Georgia, serif; font-weight: 400; font-size: 26px; margin: 0 0 4px; }
  .dlg .lede { margin-bottom: 22px; font-size: 14px; }
  .field { margin-bottom: 16px; }
  .field label { display: block; font-size: 12px; text-transform: uppercase; letter-spacing: 0.08em; color: var(--ink-soft); margin-bottom: 6px; }
  .field input {
    width: 100%; height: 42px; border-radius: 10px; border: 1px solid var(--line);
    background: var(--paper); padding: 0 12px; outline: none;
  }
  .field input:focus { border-color: var(--green); }
  .two { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; }
  .error { color: var(--red); font-size: 14px; margin: 0 0 14px; }
  .dlg-foot { display: flex; justify-content: flex-end; gap: 10px; margin-top: 10px; }

  .toast {
    position: fixed; left: 50%; bottom: 26px; transform: translate(-50%, 140px);
    background: var(--ink); color: var(--paper); padding: 12px 20px; border-radius: 999px;
    font-size: 14px; transition: transform 0.3s ease; box-shadow: 0 10px 30px rgba(0,0,0,0.2);
  }
  .toast.show { transform: translate(-50%, 0); }

  @media (max-width: 900px) {
    body { grid-template-columns: 1fr; }
    aside { position: static; height: auto; flex-direction: row; flex-wrap: wrap; gap: 14px; padding: 18px; }
    .side-group { display: flex; gap: 6px; flex-wrap: wrap; }
    .side-label { width: 100%; margin: 0; }
    .side-foot { display: none; }
    main { padding: 24px 18px 48px; }
    .strip { grid-template-columns: repeat(2, 1fr); }
    .strip > div:nth-child(3) { border-left: 0; }
    .strip > div:nth-child(n+3) { border-top: 1px solid var(--line); }
    .row { grid-template-columns: 44px 1fr auto; }
    .row .course, .row .hide-sm { display: none; }
    .row .grade-wrap { grid-column: 2 / 3; }
  }
  @media (max-width: 560px) {
    h1 { font-size: 28px; }
    .two { grid-template-columns: 1fr; }
    .strip > div { padding: 14px; }
    .strip .v { font-size: 24px; }
  }
</style>
</head>
<body>

<aside>
  <div class="logo">Regis<span>try</span></div>
  <div class="side-group">
    <div class="side-label">Courses</div>
    <div id="course-nav" class="side-group" style="flex-direction:column;gap:2px;"></div>
  </div>
  <div class="side-foot">Records live on the server. They reset when the app restarts.</div>
</aside>

<main>
  <div class="top">
    <div>
      <h1>Student roster</h1>
      <p class="lede" id="subtitle">Everyone currently enrolled.</p>
    </div>
    <button id="add-btn" class="btn solid" type="button">Add student</button>
  </div>

  <section class="strip">
    <div><div class="k">Students</div><div id="st-total" class="v">0</div><div id="st-courses" class="n">&nbsp;</div></div>
    <div><div class="k">Average</div><div id="st-avg" class="v">0.0</div><div class="n">Across all students</div></div>
    <div><div class="k">Passing</div><div id="st-pass" class="v">0%</div><div class="n">Grade 60 or higher</div></div>
    <div><div class="k">Top grade</div><div id="st-top" class="v text">-</div><div id="st-top-note" class="n">&nbsp;</div></div>
  </section>

  <div class="toolbar">
    <input id="search" class="search" type="search" placeholder="Search by name, course or ID">
    <select id="sort" class="select" aria-label="Sort by">
      <option value="id">Sort: Newest first</option>
      <option value="name">Sort: Name</option>
      <option value="grade">Sort: Grade</option>
      <option value="age">Sort: Age</option>
      <option value="course">Sort: Course</option>
    </select>
    <button id="dir" class="btn small" type="button" aria-label="Toggle sort direction">Asc</button>
  </div>

  <div id="list" class="list"></div>
  <div id="count" class="count"></div>
</main>

<dialog id="student-dialog">
  <form id="student-form" class="dlg">
    <h2 id="dialog-title">Add student</h2>
    <p class="lede">Enter the details below. Grades are out of 100.</p>
    <div class="field">
      <label for="f-name">Full name</label>
      <input id="f-name" type="text" maxlength="60" required>
    </div>
    <div class="two">
      <div class="field">
        <label for="f-age">Age</label>
        <input id="f-age" type="number" min="1" max="150" required>
      </div>
      <div class="field">
        <label for="f-grade">Grade</label>
        <input id="f-grade" type="number" min="0" max="100" step="0.1" required>
      </div>
    </div>
    <div class="field">
      <label for="f-course">Course</label>
      <input id="f-course" type="text" maxlength="60" list="course-list" required>
      <datalist id="course-list"></datalist>
    </div>
    <p id="form-error" class="error" hidden></p>
    <div class="dlg-foot">
      <button type="button" class="btn quiet" data-close>Cancel</button>
      <button type="submit" class="btn solid">Save</button>
    </div>
  </form>
</dialog>

<dialog id="confirm-dialog">
  <div class="dlg">
    <h2>Remove student?</h2>
    <p id="confirm-text" class="lede"></p>
    <div class="dlg-foot">
      <button type="button" class="btn quiet" data-close>Keep</button>
      <button type="button" id="confirm-delete" class="btn danger">Remove</button>
    </div>
  </div>
</dialog>

<div id="toast" class="toast" role="status"></div>

<script>
(() => {
  'use strict';

  const API = '/api';
  const THEME_KEY = 'registry-theme';
  const state = {
    students: [], course: '', sort: 'id', dir: 'asc',
    editingId: null, deleteId: null,
  };
  const $ = (sel) => document.querySelector(sel);

  function esc(value) {
    return String(value).replace(/[&<>"']/g, (c) => ({
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
    }[c]));
  }

  function letter(g) {
    return g >= 90 ? 'A' : g >= 80 ? 'B' : g >= 70 ? 'C' : g >= 60 ? 'D' : 'F';
  }

  function initials(name) {
    return name.split(' ').filter(Boolean).slice(0, 2).map((p) => p[0].toUpperCase()).join('');
  }

  function avatarColor(id) {
    return `hsl(${(id * 67) % 360} 42% 40%)`;
  }

  function toast(message) {
    const el = $('#toast');
    el.textContent = message;
    el.classList.add('show');
    clearTimeout(toast.timer);
    toast.timer = setTimeout(() => el.classList.remove('show'), 2400);
  }

  function debounce(fn, ms) {
    let timer;
    return (...args) => {
      clearTimeout(timer);
      timer = setTimeout(() => fn(...args), ms);
    };
  }

  async function request(path, options = {}) {
    const res = await fetch(API + path, {
      headers: { 'Content-Type': 'application/json' },
      ...options,
    });
    if (res.status === 204) return null;
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
    return data;
  }

  async function loadStudents() {
    const params = new URLSearchParams({
      search: $('#search').value.trim(),
      course: state.course,
      sort: state.sort,
      dir: state.dir,
    });
    state.students = await request(`/students?${params}`);
    renderList();
  }

  async function loadCourses() {
    const courses = await request('/courses');
    const nav = $('#course-nav');
    const allBtn = `<button class="course-btn" data-course="" aria-current="${state.course === ''}">
        <span>All students</span></button>`;
    nav.innerHTML = allBtn + courses.map((c) => `
      <button class="course-btn" data-course="${esc(c)}" aria-current="${state.course === c}">
        <span>${esc(c)}</span></button>`).join('');
    $('#course-list').innerHTML = courses.map((c) => `<option value="${esc(c)}">`).join('');
  }

  async function loadStats() {
    const s = await request('/stats');
    $('#st-total').textContent = s.total;
    $('#st-courses').textContent = `${s.courses} course${s.courses === 1 ? '' : 's'}`;
    $('#st-avg').textContent = s.average.toFixed(1);
    $('#st-pass').textContent = `${s.passRate}%`;
    $('#st-top').textContent = s.topName;
    $('#st-top-note').textContent = s.total ? `Grade ${s.topGrade}` : '\u00a0';
  }

  async function refreshAll() {
    try {
      await Promise.all([loadCourses(), loadStudents(), loadStats()]);
    } catch (err) {
      toast(err.message);
    }
  }

  function renderList() {
    const list = $('#list');
    if (state.students.length === 0) {
      list.innerHTML = '<div class="empty">No students match these filters.</div>';
    } else {
      list.innerHTML = state.students.map((s) => {
        const barClass = s.grade < 60 ? 'low' : s.grade < 70 ? 'mid' : '';
        return `
        <article class="row">
          <div class="avatar" style="background:${avatarColor(s.id)}">${esc(initials(s.name))}</div>
          <div class="who">
            <div class="name">${esc(s.name)}</div>
            <div class="meta">#${s.id}</div>
          </div>
          <div class="course hide-sm">${s.age} years old</div>
          <div class="course">${esc(s.course)}</div>
          <div class="grade-wrap">
            <div class="grade-num">${s.grade}</div>
            <div class="bar ${barClass}"><i style="width:${Math.min(s.grade, 100)}%"></i></div>
          </div>
          <div class="row-actions">
            <button class="btn quiet small" data-action="edit" data-id="${s.id}">Edit</button>
            <button class="btn quiet small danger" data-action="delete" data-id="${s.id}">Remove</button>
          </div>
        </article>`;
      }).join('');
    }
    $('#count').textContent = `Showing ${state.students.length} student${state.students.length === 1 ? '' : 's'}`;
    $('#dir').textContent = state.dir === 'asc' ? 'Asc' : 'Desc';
    $('#sort').value = state.sort;
    $('#subtitle').textContent = state.course ? `Enrolled in ${state.course}.` : 'Everyone currently enrolled.';
  }

  function openForm(student = null) {
    state.editingId = student ? student.id : null;
    $('#dialog-title').textContent = student ? 'Edit student' : 'Add student';
    $('#student-form').reset();
    $('#form-error').hidden = true;
    if (student) {
      $('#f-name').value = student.name;
      $('#f-age').value = student.age;
      $('#f-course').value = student.course;
      $('#f-grade').value = student.grade;
    }
    $('#student-dialog').showModal();
    $('#f-name').focus();
  }

  $('#student-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const body = JSON.stringify({
      name: $('#f-name').value.trim(),
      age: Number($('#f-age').value),
      course: $('#f-course').value.trim(),
      grade: Number($('#f-grade').value),
    });
    const errorBox = $('#form-error');
    errorBox.hidden = true;
    const editing = state.editingId !== null;
    try {
      if (editing) {
        await request(`/students/${state.editingId}`, { method: 'PUT', body });
      } else {
        await request('/students', { method: 'POST', body });
      }
      $('#student-dialog').close();
      toast(editing ? 'Changes saved' : 'Student added');
      await refreshAll();
    } catch (err) {
      errorBox.textContent = err.message;
      errorBox.hidden = false;
    }
  });

  $('#confirm-delete').addEventListener('click', async () => {
    try {
      await request(`/students/${state.deleteId}`, { method: 'DELETE' });
      $('#confirm-dialog').close();
      toast('Student removed');
      await refreshAll();
    } catch (err) {
      toast(err.message);
    }
  });

  $('#list').addEventListener('click', (e) => {
    const btn = e.target.closest('button[data-action]');
    if (!btn) return;
    const id = Number(btn.dataset.id);
    const student = state.students.find((s) => s.id === id);
    if (!student) return;
    if (btn.dataset.action === 'edit') {
      openForm(student);
    } else {
      state.deleteId = id;
      $('#confirm-text').textContent = `${student.name} will be removed from the roster.`;
      $('#confirm-dialog').showModal();
    }
  });

  $('#course-nav').addEventListener('click', (e) => {
    const btn = e.target.closest('button[data-course]');
    if (!btn) return;
    state.course = btn.dataset.course;
    loadCourses().catch((err) => toast(err.message));
    loadStudents().catch((err) => toast(err.message));
  });

  $('#sort').addEventListener('change', (e) => {
    state.sort = e.target.value;
    loadStudents().catch((err) => toast(err.message));
  });

  $('#dir').addEventListener('click', () => {
    state.dir = state.dir === 'asc' ? 'desc' : 'asc';
    loadStudents().catch((err) => toast(err.message));
  });

  $('#search').addEventListener('input', debounce(() => {
    loadStudents().catch((err) => toast(err.message));
  }, 250));

  $('#add-btn').addEventListener('click', () => openForm());

  document.querySelectorAll('[data-close]').forEach((btn) => {
    btn.addEventListener('click', () => btn.closest('dialog').close());
  });

  const savedTheme = localStorage.getItem(THEME_KEY);
  document.documentElement.dataset.theme = savedTheme
    || (matchMedia('(prefsers-color-scheme: dark)').matches ? 'dark' : 'light');

  refreshAll();
})();
</script>
</body>
</html>
""";
}
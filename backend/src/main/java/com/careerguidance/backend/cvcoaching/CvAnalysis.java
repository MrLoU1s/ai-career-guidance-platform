package com.careerguidance.backend.cvcoaching;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What can be read off a CV's text with no model (item D1 of the W3 plan; Decision 75): the sections it has, found by the CV's
 * own headings, its contact details, its dates, its bullets and its length, and a few checks on them. It answers W3's finding that
 * the model's review pinned generic advice to arbitrary lines ("Overall: the line 'PROFILE'. Consider placing your profile summary
 * after your contact details").
 *
 * <p>Two rules keep it honest. First, a finding is a check on the text, never a verdict on the person: the words are "I could not
 * find" or "look at", the CV's own line is quoted so the student can see what was read, and a PDF's odd line breaks are a reason
 * to say "could not find", not "is missing". Second, advice appears only when a check does not pass, and only advice the knowledge
 * base's CV guidance gives (the National Careers Service pages and the open textbook chapter it adapts): contact details, an
 * introduction under them, education with its dates, work experience with employer, title, dates and what was done, most recent
 * first, the same style throughout, and someone else's contact details left off. What the CV already shows is listed first and
 * is plain counting: no score, no percentage, no rating.
 *
 * <p>Nothing here reads outside the text it is given, logs it, or stores anything: the result is computed whenever a review is
 * opened.
 */
public final class CvAnalysis {

    /** One thing the student should look at, with the CV's own line(s) and the guidance that applies. */
    public record Check(String finding, List<String> quotes, String advice) {
    }

    /** What the CV shows, as plain statements, and what to look at: the checks that did not pass. */
    public record Result(List<String> shows, List<Check> lookAt) {
    }

    /** An introduction longer than this many words is more than "a few short lines" (cv-content). A curation parameter, not a finding. */
    static final int LONG_INTRODUCTION_WORDS = 100;

    private static final int QUOTE_CHARS = 80;
    private static final int HEADER_LINES = 10;

    // ---- the CV's own headings, and the label each is read as -----------------------------------------------------------------

    private enum Label {
        PROFILE("Introduction"), EDUCATION("Education"), EXPERIENCE("Work experience"), SKILLS("Skills"), PROJECTS("Projects"),
        VOLUNTEERING("Volunteering and activities"), AWARDS("Awards and certificates"), LANGUAGES("Languages"),
        INTERESTS("Interests"), REFEREES("References");

        private final String text;

        Label(String text) {
            this.text = text;
        }
    }

    private static final Map<Label, Set<String>> HEADINGS = new LinkedHashMap<>();

    static {
        HEADINGS.put(Label.PROFILE, Set.of("profile", "personal profile", "professional profile", "career profile", "summary",
                "professional summary", "career summary", "personal summary", "personal statement", "objective", "career objective",
                "about me", "introduction", "overview"));
        HEADINGS.put(Label.EDUCATION, Set.of("education", "academic background", "academic qualifications", "qualifications",
                "education and training", "educational background", "academic history", "education history", "academics"));
        HEADINGS.put(Label.EXPERIENCE, Set.of("experience", "work experience", "professional experience", "employment",
                "employment history", "work history", "relevant experience", "career history", "internships", "internship",
                "internship experience", "industrial attachment", "attachment", "attachments", "work attachment", "field attachment",
                "professional background", "clinical placements", "clinical placement", "clinical experience", "practicum",
                "teaching practice"));
        HEADINGS.put(Label.SKILLS, Set.of("skills", "technical skills", "key skills", "core skills", "skills and abilities",
                "relevant skills", "professional skills", "soft skills", "competencies", "core competencies", "skills summary",
                "skills and tools"));
        HEADINGS.put(Label.PROJECTS, Set.of("projects", "academic projects", "personal projects", "selected projects", "key projects",
                "project experience"));
        HEADINGS.put(Label.VOLUNTEERING, Set.of("volunteering", "volunteer experience", "volunteer work", "community service",
                "leadership", "leadership and activities", "extracurricular activities", "activities", "co curricular activities",
                "extra curricular activities", "leadership experience"));
        HEADINGS.put(Label.AWARDS, Set.of("awards", "achievements", "honours", "honors", "awards and achievements", "certifications",
                "certificates", "certifications and training", "training", "courses", "professional certifications",
                "awards and certifications"));
        HEADINGS.put(Label.LANGUAGES, Set.of("languages"));
        HEADINGS.put(Label.INTERESTS, Set.of("interests", "hobbies", "hobbies and interests", "interests and hobbies"));
        HEADINGS.put(Label.REFEREES, Set.of("references", "referees", "reference", "referee"));
    }

    // ---- patterns ----------------------------------------------------------------------------------------------------------

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<![\\w.])\\+?\\d[\\d\\s().\\-]{6,}\\d(?![\\w])");
    private static final Pattern LINK = Pattern.compile("(?i)(?:https?://\\S+|www\\.\\S+|\\b[a-z0-9\\-]+(?:\\.[a-z0-9\\-]+)*\\."
            + "(?:com|io|dev|app|net|org|me|co\\.ke|ac\\.ke|ke|edu|tech|xyz|site|online)\\b(?:/\\S*)?)");
    private static final Pattern PROFESSIONAL_NETWORK = Pattern.compile("(?i)linkedin\\.com");

    private static final String MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|"
            + "sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";
    private static final String DATE = "(?:" + MONTH + "\\s+(?:19|20)\\d\\d|(?:0?[1-9]|1[0-2])[/.](?:19|20)\\d\\d|(?:19|20)\\d\\d)";
    // between two dates: a dash of any length, "to", "until", or what a PDF's extraction makes of a dash it cannot encode (a middle
    // dot, a bar or the replacement character); seen on the real stack, 2026-10-20, where an en dash came out as a middle dot
    private static final String RANGE_SEPARATOR = "(?:\\u2013|\\u2014|\\u2212|-|to|until|\\u00B7|\\||\\uFFFD)";
    // the year may be on the second date only ("May to July 2025", "May - July 2025"): a bare month starts a range only when a month
    // and a year follow the separator (Decision 158, A4)
    private static final Pattern RANGE = Pattern.compile("(?i)(" + DATE + "|(?<![\\w])" + MONTH + "(?=\\s*" + RANGE_SEPARATOR + "\\s*" + MONTH
            + "\\s+(?:19|20)\\d\\d))\\s*" + RANGE_SEPARATOR + "\\s*(" + DATE + "|present|current|now|to date|ongoing|date)(?![\\w])");
    private static final Pattern BARE_MONTH = Pattern.compile("(?i)^" + MONTH + "$");
    private static final Pattern YEAR = Pattern.compile("(?<!\\d)(?:19|20)\\d\\d(?!\\d)");
    private static final Pattern ALPHA_MONTH_DATE = Pattern.compile("(?i)" + MONTH + "\\s+((?:19|20)\\d\\d)");
    private static final Pattern NUMERIC_MONTH_DATE = Pattern.compile("(0?[1-9]|1[0-2])[/.]((?:19|20)\\d\\d)");
    private static final Pattern MONTH_NAME = Pattern.compile("(?i)^(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)");

    private static final Pattern BULLET = Pattern.compile("^([\\u2022\\u00B7\\u25CF\\u25AA\\u25E6\\u2023\\u25A0\\uF0B7\\uF0A7*\\-\\u2013\\u2014])\\s+(.*)$");
    private static final Pattern NUMBER = Pattern.compile("\\d");
    private static final Pattern PERSONAL = Pattern.compile("(?i)^(date of birth|d\\.?o\\.?b\\.?|born|marital status|nationality|"
            + "citizenship|religion|gender|sex|age)\\s*[:\\-]\\s*\\S");

    /** Common opening words of an achievement line; the rest of the list is the "ed" ending, which most past-tense verbs have. */
    private static final Set<String> VERBS = Set.of("led", "ran", "built", "wrote", "made", "taught", "sold", "managed", "organised",
            "organized", "created", "developed", "designed", "implemented", "analysed", "analyzed", "coordinated", "delivered",
            "supported", "improved", "increased", "reduced", "launched", "trained", "mentored", "assisted", "operated", "maintained",
            "prepared", "presented", "researched", "tested", "deployed", "collaborated", "negotiated", "handled", "oversaw",
            "supervised", "tutored", "volunteered", "served", "completed", "achieved", "produced", "translated", "initiated",
            "established", "streamlined", "resolved", "planned", "recorded", "monitored", "consulted", "advised", "drafted",
            "gathered", "spoke", "chaired", "founded", "grew", "won", "raised", "fixed", "programmed", "coded", "automated");

    private CvAnalysis() {
    }

    // ---- the analysis -------------------------------------------------------------------------------------------------------

    /** Reads the CV's text (the lines {@link CvText} extracted) and returns what it shows and what to look at. */
    public static Result analyse(String text) {
        return analyse(text, false);
    }

    /** What a CV built on the platform says in place of the contact findings: its details are typed at download (FR-13 rule 13). */
    public static final String DETAILS_AT_DOWNLOAD = "This CV was built on the platform: your name and contact details are added "
            + "when you download it, so they were not checked here.";

    /**
     * @param detailsAtDownload the CV was laid out from the student's record with no name or contact details (FR-13 rule 13), so the
     *        contact checks are not made and {@link #DETAILS_AT_DOWNLOAD} is said instead
     */
    public static Result analyse(String text, boolean detailsAtDownload) {
        List<String> lines = List.of(text.replace("\r", "").split("\n", -1));
        List<Heading> headings = headingsOf(lines);
        List<String> shows = new ArrayList<>();
        List<Check> checks = new ArrayList<>();

        sectionsShown(headings, shows);
        if (detailsAtDownload) {
            shows.add(DETAILS_AT_DOWNLOAD);
        } else {
            contact(lines, headings, shows, checks);
        }
        introduction(lines, headings, shows, checks);
        education(lines, headings, shows, checks);
        experience(lines, headings, shows, checks);
        dates(lines, headings, shows, checks);
        bullets(lines, headings, shows, checks);
        results(lines, headings, shows, checks);
        personalDetails(lines, checks);
        referees(lines, headings, checks);
        shows.add("Length: " + CvText.words(text) + " words.");
        return new Result(List.copyOf(shows), List.copyOf(checks));
    }

    // ---- headings -------------------------------------------------------------------------------------------------------

    private record Heading(Label label, String line, int index) {
    }

    /**
     * The lines read as standard section headings, each with the section it is read as ("Education", "Work experience",
     * "Skills" and the rest), in the CV's order. Shared with the screening check (Decision 100(f)).
     */
    static List<Map.Entry<String, String>> headingLines(String text) {
        List<Map.Entry<String, String>> out = new ArrayList<>();
        for (Heading h : headingsOf(List.of(text.replace("\r", "").split("\n", -1)))) {
            out.add(Map.entry(h.label().text, h.line()));
        }
        return out;
    }

    /**
     * The index of the first line read as a standard section heading in the text's lines, or -1 when none is (FR-13 rule 5: a CV split
     * into record entries sends the model only what follows it, so not the name and contact lines above).
     */
    public static int firstHeadingIndex(String text) {
        List<Heading> headings = headingsOf(List.of(text.replace("\r", "").split("\n", -1)));
        return headings.isEmpty() ? -1 : headings.get(0).index();
    }

    private static List<Heading> headingsOf(List<String> lines) {
        List<Heading> found = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isEmpty() || line.length() > 45 || BULLET.matcher(line).matches()) {
                continue;
            }
            String key = line.toLowerCase(Locale.ROOT).replace("&", " and ").replaceAll("[^a-z ]", " ").replaceAll("\\s+", " ").strip();
            for (Map.Entry<Label, Set<String>> entry : HEADINGS.entrySet()) {
                if (entry.getValue().contains(key)) {
                    found.add(new Heading(entry.getKey(), line, i));
                    break;
                }
            }
        }
        return found;
    }

    /** The lines of a section: after its heading, up to the next heading. */
    private static List<String> contentOf(List<String> lines, List<Heading> headings, Heading heading) {
        int end = lines.size();
        for (Heading other : headings) {
            if (other.index() > heading.index()) {
                end = other.index();
                break;
            }
        }
        return lines.subList(heading.index() + 1, end);
    }

    private static List<Heading> of(List<Heading> headings, Label... labels) {
        List<Label> wanted = List.of(labels);
        return headings.stream().filter(h -> wanted.contains(h.label())).toList();
    }

    private static void sectionsShown(List<Heading> headings, List<String> shows) {
        if (headings.isEmpty()) {
            return;
        }
        List<String> parts = new ArrayList<>();
        Set<Label> seen = new LinkedHashSet<>();
        for (Heading heading : headings) {
            if (seen.add(heading.label())) {
                parts.add(heading.label().text + " (your heading \"" + heading.line() + "\")");
            }
        }
        shows.add("Sections I recognised by their headings: " + String.join("; ", parts) + ".");
    }

    // ---- contact details ---------------------------------------------------------------------------------------------------

    private static void contact(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        int end = headings.isEmpty() ? Math.min(HEADER_LINES, lines.size()) : Math.min(headings.get(0).index(), Math.max(HEADER_LINES, 1));
        end = Math.min(Math.max(end, Math.min(3, lines.size())), lines.size());
        List<String> header = lines.subList(0, end);
        String head = String.join("\n", header);

        Matcher email = EMAIL.matcher(head);
        boolean hasEmail = email.find();
        String withoutEmails = EMAIL.matcher(head).replaceAll(" ");
        boolean hasPhone = false;
        Matcher phone = PHONE.matcher(withoutEmails);
        while (phone.find()) {
            if (phone.group().replaceAll("\\D", "").length() >= 9) {
                hasPhone = true;
                break;
            }
        }
        List<String> links = new ArrayList<>();
        Matcher link = LINK.matcher(withoutEmails);
        while (link.find()) {
            links.add(link.group().replaceAll("[.,;]+$", ""));
        }
        boolean hasNetwork = links.stream().anyMatch(l -> PROFESSIONAL_NETWORK.matcher(l).find());

        List<String> found = new ArrayList<>();
        if (hasEmail) {
            found.add("an email address");
        }
        if (hasPhone) {
            found.add("a phone number");
        }
        if (!links.isEmpty()) {
            found.add(links.size() == 1 ? "1 link" : links.size() + " links");
        }
        if (!found.isEmpty()) {
            shows.add("Near the top of your CV I found " + String.join(", ", found) + ".");
        }
        String advice = "Give the employer a way to reach you: your name, phone number and email address, and a link to a professional "
                + "network profile such as LinkedIn if you have one. Check that every detail is correct.";
        if (!hasEmail) {
            checks.add(new Check("I could not find an email address near the top of your CV.", List.of(), advice));
        }
        if (!hasPhone) {
            checks.add(new Check("I could not find a phone number near the top of your CV.", List.of(), advice));
        }
        if (!hasNetwork) {
            checks.add(new Check("I could not find a link to a professional network profile, such as LinkedIn.", List.of(),
                    "A link to a professional network profile is worth adding if you have one."));
        }
    }

    // ---- introduction, education, experience --------------------------------------------------------------------------------

    private static void introduction(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        List<Heading> intro = of(headings, Label.PROFILE);
        if (intro.isEmpty()) {
            checks.add(new Check("I could not find an introduction (a profile or summary) under your contact details.", List.of(),
                    "Start with an introduction of a few short lines that sums up who you are and what you hope to do. It goes just "
                            + "under your name and contact details."));
            return;
        }
        Heading heading = intro.get(0);
        String body = String.join(" ", contentOf(lines, headings, heading)).strip();
        int words = body.isEmpty() ? 0 : body.split("\\s+").length;
        shows.add("Your introduction (\"" + heading.line() + "\") is " + words + " words.");
        if (words > LONG_INTRODUCTION_WORDS) {
            checks.add(new Check("Your introduction is " + words + " words, which is longer than a few short lines.",
                    List.of(quote(heading.line())), "Keep the introduction to a few short lines that sum up who you are and what you "
                            + "hope to do."));
        }
    }

    private static void education(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        List<Heading> education = of(headings, Label.EDUCATION);
        if (education.isEmpty()) {
            checks.add(new Check("I could not find an education section.", List.of(), "List the names of your qualifications, the "
                    + "school, college or university where you studied, and the dates you attended."));
            return;
        }
        List<String> content = contentOf(lines, headings, education.get(0));
        boolean year = content.stream().anyMatch(l -> YEAR.matcher(l).find());
        long filled = content.stream().filter(l -> !l.isEmpty()).count();
        shows.add("Your education section (\"" + education.get(0).line() + "\") has " + filled + (filled == 1 ? " line" : " lines")
                + (year ? " and a year." : "."));
        if (!year) {
            checks.add(new Check("I could not find a year in your education section.", List.of(quote(education.get(0).line())),
                    "Give the names of your qualifications, the school, college or university, and the dates you attended."));
        }
    }

    private static void experience(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        List<Heading> work = of(headings, Label.EXPERIENCE);
        List<Heading> alternatives = of(headings, Label.PROJECTS, Label.VOLUNTEERING);
        if (work.isEmpty() && alternatives.isEmpty()) {
            checks.add(new Check("I could not find a work experience, projects or volunteering section.", List.of(),
                    "If you are applying for your first job, focus on skills you have learned through projects, work experience or "
                            + "volunteering."));
            return;
        }
        for (Heading heading : work) {
            List<String> content = contentOf(lines, headings, heading);
            long ranges = content.stream().filter(l -> RANGE.matcher(l).find()).count();
            if (ranges == 0) {
                checks.add(new Check("I could not find the dates you worked in your work experience section.",
                        List.of(quote(heading.line())), "For each experience, give the employer name, your job title, the dates you "
                                + "worked there and what you did, usually in two or three lines."));
            } else {
                shows.add("Your work experience (\"" + heading.line() + "\") has " + ranges + (ranges == 1 ? " date range." : " date ranges."));
            }
        }
    }

    // ---- dates -----------------------------------------------------------------------------------------------------------------

    private record Range(int start, int end, String line, String startText, String endText) {
    }

    /** Year and month of a date as a number that orders by time; a year alone is January for a start and December for an end. */
    private static int ordinal(String date, boolean asEnd) {
        String d = date.strip().toLowerCase(Locale.ROOT);
        if (d.matches("present|current|now|to date|ongoing|date")) {
            return Integer.MAX_VALUE;
        }
        Matcher alpha = ALPHA_MONTH_DATE.matcher(d);
        Matcher numeric = NUMERIC_MONTH_DATE.matcher(d);
        if (alpha.find()) {
            Matcher name = MONTH_NAME.matcher(d);
            name.find();
            int month = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(name.group(1)) + 1;
            return Integer.parseInt(alpha.group(1)) * 12 + month;
        }
        if (numeric.find()) {
            return Integer.parseInt(numeric.group(2)) * 12 + Integer.parseInt(numeric.group(1));
        }
        Matcher year = YEAR.matcher(d);
        return year.find() ? Integer.parseInt(year.group()) * 12 + (asEnd ? 12 : 1) : 0;
    }

    private static List<Range> rangesIn(List<String> lines) {
        List<Range> found = new ArrayList<>();
        for (String line : lines) {
            Matcher m = RANGE.matcher(line);
            while (m.find()) {
                String start = m.group(1);
                int end = ordinal(m.group(2), true);
                if (BARE_MONTH.matcher(start.strip()).matches()) {
                    // the year is the second date's; a start month after the end month is in the year before ("November to February 2025")
                    Matcher year = YEAR.matcher(m.group(2));
                    if (year.find()) {
                        start = start.strip() + " " + year.group();
                        if (ordinal(start, false) > end) {
                            start = start.strip().replaceAll("\\d{4}$", String.valueOf(Integer.parseInt(year.group()) - 1));
                        }
                    }
                }
                found.add(new Range(ordinal(start, false), end, line, start, m.group(2)));
            }
        }
        return found;
    }

    private static void dates(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        List<Range> all = rangesIn(lines);
        if (all.isEmpty()) {
            return;
        }
        // an end before its start is a slip the student can fix at once
        List<String> backwards = all.stream().filter(r -> r.start() > 0 && r.end() > 0 && r.end() < r.start()).map(r -> quote(r.line())).distinct().toList();
        if (!backwards.isEmpty()) {
            checks.add(new Check("A date range ends before it starts.", backwards,
                    "Check the dates you attended or worked, and keep the same style throughout."));
        }
        // the same style throughout: a month written as a word in one place and as a number in another
        boolean words = false;
        boolean numbers = false;
        for (Range r : all) {
            for (String t : List.of(r.startText(), r.endText())) {
                words |= ALPHA_MONTH_DATE.matcher(t).find();
                numbers |= NUMERIC_MONTH_DATE.matcher(t).find();
            }
        }
        if (words && numbers) {
            checks.add(new Check("Your dates are written in two ways: months as words (for example \"August 2026\") and as numbers "
                    + "(for example \"08/2026\").", all.stream().map(r -> quote(r.line())).distinct().limit(3).toList(),
                    "Use the same style throughout."));
        }
        // most recent first within each experience section
        for (Heading heading : of(headings, Label.EXPERIENCE, Label.PROJECTS, Label.VOLUNTEERING)) {
            List<Range> within = rangesIn(contentOf(lines, headings, heading));
            if (within.size() >= 2 && within.get(0).start() > 0 && ascending(within)) {
                checks.add(new Check("The entries under \"" + heading.line() + "\" run from the oldest to the newest.",
                        List.of(quote(within.get(0).line()), quote(within.get(within.size() - 1).line())),
                        "Within your work history, list the most recent experience first."));
            }
        }
        shows.add("Dates: I found " + all.size() + (all.size() == 1 ? " date range." : " date ranges."));
    }

    private static boolean ascending(List<Range> ranges) {
        boolean strictlyRising = false;
        for (int i = 1; i < ranges.size(); i++) {
            if (ranges.get(i).start() < ranges.get(i - 1).start()) {
                return false;
            }
            strictlyRising |= ranges.get(i).start() > ranges.get(i - 1).start();
        }
        return strictlyRising;
    }

    // ---- bullets -----------------------------------------------------------------------------------------------------------

    private static void bullets(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        List<String> scope = new ArrayList<>();
        List<Heading> sections = of(headings, Label.EXPERIENCE, Label.PROJECTS, Label.VOLUNTEERING);
        for (Heading heading : sections) {
            scope.addAll(contentOf(lines, headings, heading));
        }
        if (sections.isEmpty()) {
            scope.addAll(lines);
        }
        int bullets = 0;
        int withVerb = 0;
        int withNumber = 0;
        Set<String> marks = new LinkedHashSet<>();
        for (String line : lines) {
            Matcher m = BULLET.matcher(line);
            if (m.matches()) {
                marks.add(m.group(1));
            }
        }
        for (String line : scope) {
            Matcher m = BULLET.matcher(line);
            if (!m.matches()) {
                continue;
            }
            bullets++;
            String first = m.group(2).split("\\s+", 2)[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
            if (VERBS.contains(first) || (first.length() >= 5 && first.endsWith("ed"))) {
                withVerb++;
            }
            if (NUMBER.matcher(m.group(2)).find()) {
                withNumber++;
            }
        }
        if (bullets > 0) {
            shows.add("Bullet points: " + bullets + (sections.isEmpty() ? "" : " under your experience") + "; " + withVerb
                    + " start with an action verb and " + withNumber + " contain a number.");
        }
        if (marks.size() > 1) {
            checks.add(new Check("Your bullet points use different symbols: " + String.join(" ", marks) + ".", List.of(),
                    "Use headings and bullet points, in the same style throughout."));
        }
    }

    // ---- what came of it (item D2) --------------------------------------------------------------------------------------------

    /**
     * Words that point to a result: something grew, was delivered, was won or was finished. A list written to be generous, because
     * the check says "I could not find", and a list that is too short would say it too often.
     */
    private static final Pattern RESULT_WORDS = Pattern.compile("(?i)\\b(increas\\w*|reduc\\w*|improv\\w*|sav(?:ed|ing|ings)|grew|grow\\w*|"
            + "boost\\w*|deliver\\w*|launch\\w*|won|award\\w*|achiev\\w*|result\\w*|led to|leading to|so that|enabled|ahead of|on time|"
            + "ranked|selected|recogni[sz]\\w*|deployed|published|completed|passed|exceed\\w*|surpass\\w*|cut)\\b");

    private static final int MOST_ENTRIES_NAMED = 4;

    /** One experience, project or activity: its first line (the title) and what is written about it. */
    private record Entry(String title, List<String> body) {
    }

    /**
     * The knowledge base's skills guidance says what counts is the result, so for each experience note what you did and what came of
     * it. This looks, entry by entry, for a number or a word that points to a result. It cannot tell a result from a duty that
     * happens to contain a number, so it says only that it could not find one, and names the entry.
     */
    private static void results(List<String> lines, List<Heading> headings, List<String> shows, List<Check> checks) {
        List<String> without = new ArrayList<>();
        List<String> with = new ArrayList<>();
        for (Heading heading : of(headings, Label.EXPERIENCE, Label.PROJECTS, Label.VOLUNTEERING)) {
            for (Entry entry : entriesOf(contentOf(lines, headings, heading))) {
                boolean result = entry.body().stream().anyMatch(l -> NUMBER.matcher(l).find() || RESULT_WORDS.matcher(l).find());
                (result ? with : without).add(quote(entry.title()));
            }
        }
        if (!with.isEmpty()) {
            shows.add("I found a number or a word pointing to a result in: " + String.join("; ", with.stream().map(t -> "\"" + t + "\"")
                    .toList()) + ".");
        }
        for (String title : without.stream().limit(MOST_ENTRIES_NAMED).toList()) {
            checks.add(new Check("I could not find what came of it in this entry: a number or a word that points to a result.",
                    List.of(title), "What counts is the result, so for each experience note what you did and what came of it."));
        }
    }

    /** Groups a section's lines into entries: a title line, then bullets or sentences about it. A date line belongs to the title. */
    private static List<Entry> entriesOf(List<String> content) {
        List<Entry> entries = new ArrayList<>();
        String title = null;
        List<String> body = new ArrayList<>();
        for (String line : content) {
            if (line.isEmpty()) {
                continue;
            }
            Matcher bullet = BULLET.matcher(line);
            boolean dateLine = RANGE.matcher(line).find() && line.split("\\s+").length <= 8;
            if (bullet.matches()) {
                body.add(bullet.group(2));
            } else if (dateLine) {
                continue;
            } else if (line.split("\\s+").length >= 8 && title != null) {
                body.add(line);
            } else {
                if (title != null && !body.isEmpty()) {
                    entries.add(new Entry(title, body));
                    body = new ArrayList<>();
                    title = null;
                }
                if (title == null) {
                    title = line; // a second short line under the same title (an employer after a job title) is part of the title
                }
            }
        }
        if (title != null && !body.isEmpty()) {
            entries.add(new Entry(title, body));
        }
        return entries;
    }

    // ---- personal details and references ---------------------------------------------------------------------------------------

    private static void personalDetails(List<String> lines, List<Check> checks) {
        List<String> found = lines.stream().filter(l -> PERSONAL.matcher(l).find()).map(CvAnalysis::quote).limit(3).toList();
        if (!found.isEmpty()) {
            checks.add(new Check("Your CV gives personal details that the UK National Careers Service leaves out.", found,
                    "The UK National Careers Service advises leaving out your age, your date of birth, whether you are married and "
                            + "your nationality. That is UK guidance; it does not tell you what employers in your own country expect."));
        }
    }

    private static void referees(List<String> lines, List<Heading> headings, List<Check> checks) {
        for (Heading heading : of(headings, Label.REFEREES)) {
            List<String> content = contentOf(lines, headings, heading);
            boolean contact = content.stream().anyMatch(l -> EMAIL.matcher(l).find() || PHONE.matcher(EMAIL.matcher(l).replaceAll(" "))
                    .results().anyMatch(r -> r.group().replaceAll("\\D", "").length() >= 9));
            if (contact) {
                checks.add(new Check("Your references section gives someone else's contact details.", List.of(quote(heading.line())),
                        "The UK National Careers Service advises against putting someone else's contact details on your CV, and suggests "
                                + "saying that references are available on request. That is UK guidance; it does not tell you what "
                                + "employers in your own country expect."));
            }
        }
    }

    private static String quote(String line) {
        String text = line.strip();
        return text.length() > QUOTE_CHARS ? text.substring(0, QUOTE_CHARS).strip() + "…" : text;
    }
}

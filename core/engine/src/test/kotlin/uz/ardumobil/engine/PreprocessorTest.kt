package uz.ardumobil.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uz.ardumobil.engine.sketch.SketchPreprocessor

class PreprocessorTest {
    private fun run(vararg files: Pair<String, String>) =
        SketchPreprocessor().process(files.map { SketchPreprocessor.InoFile(it.first, it.second) })

    @Test fun addsIncludeAndPrototypes() {
        val r = run("A.ino" to """
            int led = 13;
            void setup() { pinMode(led, OUTPUT); blink(3); }
            void loop() {}
            void blink(int n) { for (int i = 0; i < n; i++) {} }
        """.trimIndent())
        assertTrue(r.cpp.startsWith("#include <Arduino.h>\n"))
        assertTrue(r.prototypes.contains("void blink(int n);"))
        assertTrue(r.prototypes.contains("void setup();"))
        // prototip birinchi funksiyadan oldin
        assertTrue(r.cpp.indexOf("void blink(int n);") < r.cpp.indexOf("void setup() {"))
    }

    @Test fun structDefinedAfterFirstFunction() {
        // Arduino IDE 1.8 dagi xato: prototip struct'dan oldin qo'yilardi
        val r = run("S.ino" to """
            void out(const char* s) { }
            struct Btn { int pin; bool st; };
            Btn a;
            int readBtn(Btn& b) { return b.pin; }
            void setup() { readBtn(a); }
            void loop() {}
        """.trimIndent())
        val proto = r.cpp.indexOf("int readBtn(Btn& b);")
        val structPos = r.cpp.indexOf("struct Btn")
        assertTrue("prototip bor", proto >= 0)
        assertTrue("prototip struct'dan keyin", proto > structPos)
        assertTrue(r.cpp.indexOf("void out(const char* s);") < r.cpp.indexOf("void out(const char* s) {"))
    }

    @Test fun skipsExistingPrototypesIsrAndDefaults() {
        val r = run("P.ino" to """
            void f(int a);
            ISR(TIMER1_COMPA_vect) { }
            void g(int x = 3) { }
            void f(int b) { }
            static inline unsigned long h(void) { return 1; }
            void setup() {} void loop() {}
        """.trimIndent())
        assertFalse(r.prototypes.any { it.contains(" f(") })
        assertFalse(r.prototypes.any { it.contains("ISR") })
        assertFalse(r.prototypes.any { it.contains(" g(") })
        assertTrue(r.prototypes.contains("static inline unsigned long h(void);"))
    }

    @Test fun ignoresCommentsStringsAndControlFlow() {
        val r = run("C.ino" to """
            // void fake() {}
            /* int also(int) { } */
            const char* s = "void notreal() {";
            void setup() {
              if (1) { }
              while (0) { }
            }
            void loop() {}
        """.trimIndent())
        assertEquals(listOf("void setup();", "void loop();"), r.prototypes)
    }

    @Test fun lineDirectivesKeepOriginalLines() {
        val r = run("M.ino" to "void setup() {}\nvoid loop() {}\nint x = ;", "B.ino" to "void b() {}")
        val lines = r.cpp.lines()
        // "int x = ;" asl faylda 3-qator: undan oldingi #line hisobini tekshiramiz
        val idx = lines.indexOf("int x = ;")
        var ln = -1; var file = ""
        for (i in idx downTo 0) {
            val m = Regex("^#line (\\d+) \"(.*)\"$").find(lines[i])
            if (m != null) { ln = m.groupValues[1].toInt() + (idx - i - 1); file = m.groupValues[2]; break }
        }
        assertEquals("M.ino", file)
        assertEquals(3, ln)
        assertTrue(r.cpp.contains("#line 1 \"B.ino\""))
        assertTrue(r.prototypes.contains("void b();"))
    }

    @Test fun multilineSignatureAndPointers() {
        val r = run("X.ino" to """
            char *
            name(int a,
                 int b) { return 0; }
            const uint8_t& ref() { static uint8_t v; return v; }
            void setup(){} void loop(){}
        """.trimIndent())
        assertTrue(r.prototypes.toString(), r.prototypes.contains("char * name(int a, int b);"))
        assertTrue(r.prototypes.contains("const uint8_t& ref();"))
    }

    @Test fun enumAndTypedefOrdering() {
        val r = run("E.ino" to """
            void a() {}
            enum State { IDLE, RUN };
            typedef struct { int x; } Pt;
            State st(Pt p) { return IDLE; }
            void setup(){} void loop(){}
        """.trimIndent())
        val p = r.cpp.indexOf("State st(Pt p);")
        assertTrue(p > r.cpp.indexOf("typedef struct"))
    }
}

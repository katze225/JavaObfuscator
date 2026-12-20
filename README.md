# JavaObfuscator

Java obfuscator with Minecraft plugins supports. 
Based on [ColonialObfuscator](https://github.com/ColonialBuilders/ColonialObfuscator)

## Features

- **String Encryption** - Encrypts string constants with XOR-based encryption
- **Number Obfuscation** - Obfuscates integer, long, float, and double constants
- **Boolean Obfuscation** - Transforms boolean values with complex expressions
- **Expression Obfuscation** - Rewrites int/boolean constants as inline arithmetic expressions
- **Flow Obfuscation** - Opaque predicates, control-flow bridges and fake exception guards
- **Dispatcher** - Converts methods to use dispatcher pattern
- **Shuffle** - Randomizes order of fields and methods
- **Field Access** - Redirects field reads/writes through generated accessor methods
- **Trash Code** - Injects unreachable junk code into methods

## Obfuscation
Before:
```
         public boolean returnTrue() {
             return true;
         }

         public boolean returnFalse() {
             return false;
         }

         public void testConditions(int n, int n2, int n3) {
             if (n == 200) {
                 System.out.println("n is 200");
             }
             if (n2 == 500) {
                 System.out.println("test2 is 500");
             }
             if (n3 != -1) {
                 System.out.println("n2 is not -1");
             }
         }
     }
```

After:
```
public class Test {
         static char[] кГБфбдГТЕжкД_ЭнЮгЧЙйАнЗроорцПРяЖФИНшйюЮмкЯУмЇиЙГИЖтЪА;
         static int хщЮрГЕІирІвряРауГфПИцШИиРвздЮЖщЭЯРряюКбИ;

         public void testConditions(int n, int n2, int n3) {
             this.кГБфбдГТЕжкД_жЖЮШАкляіЙвВїиЩьЬюМШЧеФекаьхУтВмвщЩщювЫШ(
                 0x582A5BE7 ^ 0x582A508B,
                 new Object[]{n, n2, n3}
             );
         }

         private void кГБфбдГТЕжкД_ЧкязФвуТыжЦэфнХЗхЬчрЛТщптЩтюцКУниТЙРИЪГВ(int n, int n2, int n3) {
             if (n == (0x7361D762 ^ кГБфбдГТЕжкД_ещмСРУУалнГлВпоЫЬЭОХХоиуЫмєЇпкУцДоСзЕвСц(
                 -1308310402, 399363459, -1429195483, -712292576))) {
                 System.out.println(ЯУШЇюЙдыгЛшТпхеДчфЬкХйЕцюЩПкРБчГЖСэнІВжЙ(...));
             }
             if (n2 == (0x56F338AE ^ кГБфбдГТЕжкД_ещмСРУУалнГлВпоЫЬЭОХХоиуЫмєЇпкУцДоСзЕвСц(
                 174662077, -491941917, -674906218, -1928584349))) {
                 System.out.println(ЯУШЇюЙдыгЛшТпхеДчфЬкХйЕцюЩПкРБчГЖСэнІВжЙ(...));
             }
             if (n3 != (0xC0A86905 ^ кГБфбдГТЕжкД_ещмСРУУалнГлВпоЫЬЭОХХоиуЫмєЇпкУцДоСзЕвСц(...))) {
                 System.out.println(ЯУШЇюЙдыгЛшТпхеДчфЬкХйЕцюЩПкРБчГЖСэнІВжЙ(...));
             }
         }

         public boolean returnTrue() {
             return (Boolean)this.кГБфбдГТЕжкД_жЖЮШАкляіЙвВїиЩьЬюМШЧеФекаьхУтВмвщЩщювЫШ(
                 0x289DDE0C ^ 0x289D9FD7, new Object[0]
             );
         }

         public boolean returnFalse() {
             return (Boolean)this.кГБфбдГТЕжкД_жЖЮШАкляіЙвВїиЩьЬюМШЧеФекаьхУтВмвщЩщювЫШ(
                 0x3631CF9A ^ 0x3631D9A5, new Object[0]
             );
         }
     }
```

## How to run

Requires Java 21+ to run/build. Output JARs work on Java 7+.

```bash
java -jar JavaObfuscator.jar <input.jar> <output.jar> [options]
```

If no transformer options are specified, **all transformers are enabled by default**.

### Options

- `--names-length <n>` — length of generated identifiers (default: 40)
- `--numbers` — number obfuscation
- `--strings` — string encryption
- `--booleans` — boolean obfuscation
- `--expression` — inline arithmetic/boolean expressions
- `--flow` — control-flow obfuscation (`FlowCondition` + `FlowException`)
- `--dispatcher` — dispatcher transformation
- `--shuffle` — shuffle fields and methods
- `--field-access` — field access through generated accessors
- `--trash` — inject junk code
- `--zip-comment` — add a ZIP comment
- `--zip-comment-text <text>` — custom ZIP comment
- `--seed <n>` — reproducible output
- `--classpath <path>` / `--libs <path>` — extra JAR/directory with dependencies for correct stack map frame resolution (repeatable, supports `dir/*`)

### Libraries

For correct stack map frames the obfuscator needs the class hierarchy of external
classes (for example Paper/Bukkit API). It automatically checks `libs/` and `lib/`
next to the input JAR, and additionally uses the system classpath. If nothing is
found, a warning is printed and some external type merges may fall back to
`java/lang/Object`. In that case pass the server API / dependency JARs explicitly:

```bash
java -jar JavaObfuscator.jar input.jar output.jar --libs path/to/paper-api.jar
```

More details in the [wiki](https://github.com/katze225/JavaObfuscator/wiki/).

## Author

by @core2k21 (tg)

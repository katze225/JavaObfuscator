# JavaObfuscator

Java obfuscator with Minecraft plugin support. Based on [ColonialObfuscator](https://github.com/ColonialBuilders/ColonialObfuscator).

## Features
- String encryption (XOR)
- Number obfuscation (int, long, float, double)
- Boolean obfuscation
- Expression obfuscation (inline arithmetic/boolean)
- Flow obfuscation (opaque predicates, control-flow bridges, fake exception guards)
- Dispatcher pattern
- Field and method shuffling
- Field access through generated accessors
- Trash code injection

## Example

Before:
```java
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
```

After:
```java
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

## Usage
Requires Java 21+ to run/build. Output JARs target Java 7+.

```bash
java -jar JavaObfuscator.jar <input.jar> <output.jar> [options]
```

Without transformer flags, all transformers are enabled.

- `--names-length <n>` — identifier length (default: 40)
- `--numbers` — number obfuscation
- `--strings` — string encryption
- `--booleans` — boolean obfuscation
- `--expression` — inline expressions
- `--flow` — control-flow obfuscation (`FlowCondition` + `FlowException`)
- `--dispatcher` — dispatcher pattern
- `--shuffle` — shuffle fields and methods
- `--field-access` — field accessors
- `--trash` — junk code
- `--zip-comment` — add ZIP comment
- `--zip-comment-text <text>` — custom ZIP comment
- `--seed <n>` — deterministic output
- `--classpath <path>` / `--libs <path>` — extra JARs or dirs for stack map frames (repeatable, supports `dir/*`)

### Dependencies
Looks in `libs/` and `lib/` next to the input jar for dependencies. If it can't find Paper/Bukkit API, pass it with `--libs`:

```bash
java -jar JavaObfuscator.jar input.jar output.jar --libs path/to/libs
```

### Examples

Paper/Bukkit plugin:

```bash
java -jar JavaObfuscator.jar PowerClans.jar PowerClans-obf.jar --libs "target/libs/*"
```

Fabric mod:

```bash
java -jar JavaObfuscator.jar build/libs/mymod.jar build/libs/mymod-obf.jar \
  --libs "libs/*" --libs "$HOME/.gradle/caches/fabric-loom"
```

Minecraft client (MCP / custom client):

```bash
java -jar JavaObfuscator.jar MyClient.jar MyClient-obf.jar \
  --libs "libs/*" --libs "lib/*" --libs "jars/*"
```


## Author
[@core2k21](https://t.me/core2k21)

package me.katze225;

import me.katze225.object.ObfuscatorSettings;

public class Main {
    public static void main(String[] args) {
        if (args.length < 2 || isHelp(args[0])) {
            printUsage("Missing input and output arguments.");
            return;
        }

        ObfuscatorSettings settings = parseArgs(args);
        if (settings == null) {
            printUsage("Incorrect arguments.");
            return;
        }

        Obfuscator obfuscator = new Obfuscator(settings);

        System.out.println("// by @core2k21 (tg)");
        System.out.println("Starting... ");
        if (obfuscator.run()) {
            System.out.println("Done!");
        } else {
            System.err.println("Obfuscation failed.");
            System.exit(1);
        }
    }

    private static ObfuscatorSettings parseArgs(String[] args) {
        if (args.length < 2) {
            return null;
        }

        String inputPath = args[0];
        String outputPath = args[1];

        int namesLength = 40;
        String zipCommentText = "by @core2k21 (tg)";

        boolean anyTransformerSpecified = false;

        boolean enabledNumbers = false;
        boolean enabledStrings = false;
        boolean enabledBooleans = false;
        boolean enabledFlow = false;
        boolean enabledDispatcher = false;
        boolean enabledShuffle = false;
        boolean enabledFieldAccess = false;
        boolean enabledTrash = false;
        boolean enabledExpression = false;
        boolean enabledZipComment = false;
        Long seed = null;
        java.util.List<String> classpath = new java.util.ArrayList<>();

        for (int i = 2; i < args.length; i++) {
            String arg = args[i];
            if (arg == null || arg.trim().isEmpty()) {
                continue;
            }

            if (isHelp(arg)) {
                return null;
            }

            if (!arg.startsWith("--")) continue;

            // аргументы с параметрами
            if (arg.equalsIgnoreCase("--names-length")) {
                if (i + 1 >= args.length) return null;

                try {
                    int parsedNum = Integer.parseInt(args[++i]);
                    if (parsedNum <= 0) return null;
                    namesLength = parsedNum;
                } catch (NumberFormatException e) {
                    printUsage("Invalid number for --names-length");
                    return null;
                }
            } else if (arg.equalsIgnoreCase("--zip-comment-text")) {
                if (i + 1 >= args.length) return null;

                String parsedStr = args[++i];
                if (parsedStr == null || parsedStr.trim().isEmpty()) return null;
                zipCommentText = parsedStr;
            } else if (arg.equalsIgnoreCase("--seed")) {
                if (i + 1 >= args.length) return null;

                try {
                    seed = Long.parseLong(args[++i]);
                } catch (NumberFormatException e) {
                    printUsage("Invalid number for --seed");
                    return null;
                }
            } else if (arg.equalsIgnoreCase("--classpath") || arg.equalsIgnoreCase("--libs")) {
                if (i + 1 >= args.length) return null;
                classpath.add(args[++i]);
            }

            // без параметров
            if (arg.equalsIgnoreCase("--numbers")) {
                enabledNumbers = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--strings")) {
                enabledStrings = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--booleans")) {
                enabledBooleans = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--flow")) {
                enabledFlow = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--dispatcher")) {
                enabledDispatcher = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--shuffle")) {
                enabledShuffle = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--field-access")) {
                enabledFieldAccess = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--trash")) {
                enabledTrash = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--expression")) {
                enabledExpression = true;
                anyTransformerSpecified = true;
            } else if (arg.equalsIgnoreCase("--zip-comment")) {
                enabledZipComment = true;
                anyTransformerSpecified = true;
            } else if (!arg.equalsIgnoreCase("--names-length")
                    && !arg.equalsIgnoreCase("--zip-comment-text")
                    && !arg.equalsIgnoreCase("--seed")
                    && !arg.equalsIgnoreCase("--classpath")
                    && !arg.equalsIgnoreCase("--libs")) {
                printUsage("Unknown option: " + arg);
                return null;
            }
        }

        boolean enableAll = !anyTransformerSpecified;

        return new ObfuscatorSettings(
                namesLength,
                inputPath,
                outputPath,
                enableAll || enabledNumbers,
                enableAll || enabledStrings,
                enableAll || enabledBooleans,
                enableAll || enabledFlow,
                enableAll || enabledDispatcher,
                enableAll || enabledShuffle,
                enableAll || enabledFieldAccess,
                enableAll || enabledTrash,
                enableAll || enabledExpression,
                enableAll || enabledZipComment,
                zipCommentText,
                seed,
                classpath
        );
    }

    private static boolean isHelp(String command) {
        if (command == null) return false;
        return "--help".equals(command) || "-h".equals(command) || "-help".equals(command);
    }

    private static void printUsage(String error) {
        if (error != null && !error.trim().isEmpty()) {
            System.err.println(error);
        }
        System.out.println("Usage: java -jar JavaObfuscator.jar <input.jar> <output.jar> [options]");
        System.out.println("Options:");
        System.out.println("  --names-length <n>      Name length for generated identifiers (default 40)");
        System.out.println("  --numbers               NumberObfuscation");
        System.out.println("  --strings               StringEncryption");
        System.out.println("  --booleans              Booleans");
        System.out.println("  --flow                  Flow (opaque predicates and fake exception guards)");
        System.out.println("  --dispatcher            Dispatcher");
        System.out.println("  --shuffle               Shuffle");
        System.out.println("  --field-access          FieldAccess (field access through accessors)");
        System.out.println("  --trash                 Trash");
        System.out.println("  --expression            Expression (inline complex constant expressions)");
        System.out.println("  --zip-comment           ZipComment (jar comment)");
        System.out.println("  --zip-comment-text <t>  Zip comment text");
        System.out.println("  --seed <n>              Seed for reproducible output (default: random)");
        System.out.println("  --classpath <path>      Extra jar/dir with dependencies for frame resolution (repeatable)");
        System.out.println("  --libs <path>           Alias for --classpath");
        System.out.println("If no transformer options are provided, all transformers are enabled.");
    }
}
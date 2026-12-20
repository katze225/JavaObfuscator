package me.katze225;

import lombok.Getter;
import me.katze225.object.ObfuscatorSettings;
import me.katze225.transformer.ITransformer;
import me.katze225.transformer.impl.BooleansTransformer;
import me.katze225.transformer.impl.DispatcherTransformer;
import me.katze225.transformer.impl.ExpressionTransformer;
import me.katze225.transformer.impl.FieldAccessTransformer;
import me.katze225.transformer.impl.FlowConditionTransformer;
import me.katze225.transformer.impl.FlowExceptionTransformer;
import me.katze225.transformer.impl.NumbersTransformer;
import me.katze225.transformer.impl.ShuffleTransformer;
import me.katze225.transformer.impl.StringTransformer;
import me.katze225.transformer.impl.TrashTransformer;
import me.katze225.utility.StringUtility;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class Obfuscator {
    @Getter
    private ObfuscatorSettings settings;
    @Getter
    private String prefix;
    private Map<String, ClassNode> classes = new HashMap<>();
    private Map<String, byte[]> originalClassBytes = new HashMap<>();
    private final Map<String, ClassInfo> classInfoCache = new HashMap<>();
    private final Set<String> missingClassInfo = new HashSet<>();
    private final Map<String, ClassLocation> classPathIndex = new HashMap<>();
    private final Map<String, ZipFile> openZipFiles = new HashMap<>();
    private final Set<String> warnedMissingTypes = new HashSet<>();
    private int missingTypeWarnings = 0;
    private static final int CLASS_READER_FLAGS = ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES;

    public Obfuscator(ObfuscatorSettings settings) {
        this.settings = settings;
        indexClasspath();
        if (settings.getSeed() != null) {
            ITransformer.RANDOM.setSeed(settings.getSeed());
            StringUtility.setSeed(settings.getSeed());
        }
        this.prefix = StringUtility.randomPrefix();
    }

    public boolean run() {
        try {
            loadClasses();
            applyTransformers();
            writeOutput();
            if (!missingClassInfo.isEmpty()) {
                System.err.println("[WARN] Frame resolution: " + missingClassInfo.size()
                        + " external class(es) could not be resolved; pass --classpath/--libs if verification fails");
            }
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    private void loadClasses() throws IOException {
        System.out.println("Reading JAR file: " + settings.getInputPath());
        Path inputPath = Paths.get(settings.getInputPath());
        if (!Files.exists(inputPath)) {
            throw new IOException("Input JAR file not found: " + settings.getInputPath());
        }
        JarFile jarFile = new JarFile(settings.getInputPath());
        jarFile.stream().forEach(entry -> {
            try {
                if (entry.getName().endsWith(".class")) {
                    final byte[] classBytes = toByteArray(jarFile.getInputStream(entry));
                    final ClassReader classReader = new ClassReader(classBytes);
                    final ClassNode classNode = new ClassNode();
                    classReader.accept(classNode, CLASS_READER_FLAGS);
                    classes.put(classNode.name, classNode);
                    originalClassBytes.put(classNode.name, classBytes);
                }
            } catch (final Exception e) {
                e.printStackTrace();
            }
        });
        jarFile.close();
        System.out.println("Loaded " + classes.size() + " classes");
    }

    private void applyTransformers() {
        List<ITransformer> transformers = buildTransformers();
        for (ITransformer transformer : transformers) {
            transformer.setPrefix(prefix);
            transformer.setNameLength(settings.getNamesLength());
        }
        for (ITransformer transformer : transformers) {
            System.out.println("Applying " + transformer.getClass().getSimpleName() + "...");
            for (ClassNode classNode : classes.values()) {
                try {
                    transformer.modify(classNode);
                } catch (Exception e) {
                    System.err.println("Error applying transformer to class: " + classNode.name);
                    e.printStackTrace();
                }
            }
        }
    }

    private List<ITransformer> buildTransformers() {
        List<ITransformer> transformers = new ArrayList<>();
        if (settings.isEnabledTrash()) {
            transformers.add(new TrashTransformer());
        }
        if (settings.isEnabledExpression()) {
            transformers.add(new ExpressionTransformer());
        }
        if (settings.isEnabledString()) {
            transformers.add(new StringTransformer());
        }
        if (settings.isEnabledNumbers()) {
            transformers.add(new NumbersTransformer());
        }
        if (settings.isEnabledBoolean()) {
            transformers.add(new BooleansTransformer());
        }
        if (settings.isEnabledFlow()) {
            transformers.add(new FlowConditionTransformer());
            transformers.add(new FlowExceptionTransformer());
        }
        if (settings.isEnabledDispatcher()) {
            transformers.add(new DispatcherTransformer());
        }
        if (settings.isEnabledShuffle()) {
            transformers.add(new ShuffleTransformer());
        }
        if (settings.isEnabledFieldAccess()) {
            transformers.add(new FieldAccessTransformer());
        }
        return transformers;
    }

    private void writeOutput() throws IOException {
        System.out.println("Writing JAR file: " + settings.getOutputPath());
        try (JarOutputStream jarOut = new JarOutputStream(new FileOutputStream(settings.getOutputPath()))) {
            Path inputPath = Paths.get(settings.getInputPath());
            if (!Files.exists(inputPath)) {
                throw new IOException("Input JAR file not found: " + settings.getInputPath());
            }
            
            try (JarFile inputJar = new JarFile(settings.getInputPath())) {
                inputJar.stream().forEach(entry -> {
                    try {
                        if (!entry.getName().endsWith(".class") && !entry.isDirectory()
                                && !isSignatureEntry(entry.getName())) {
                            jarOut.putNextEntry(new ZipEntry(entry.getName()));
                            jarOut.write(toByteArray(inputJar.getInputStream(entry)));
                            jarOut.closeEntry();
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                });
            }

            for (ClassNode classNode : classes.values()) {
                stripFrames(classNode);
                ClassWriter classWriter = new CustomClassWriter(ClassWriter.COMPUTE_FRAMES);
                try {
                    classNode.accept(classWriter);
                    final JarEntry jarEntry = new JarEntry(classNode.name.concat(".class"));
                    jarOut.putNextEntry(jarEntry);
                    jarOut.write(classWriter.toByteArray());
                    jarOut.closeEntry();
                } catch (Exception e) {
                    System.err.println("Error writing class: " + classNode.name);
                    e.printStackTrace();
                    try {
                        byte[] originalBytes = originalClassBytes.get(classNode.name);
                        if (originalBytes == null) {
                            throw new IllegalStateException("Missing original bytes");
                        }
                        final JarEntry jarEntry = new JarEntry(classNode.name.concat(".class"));
                        jarOut.putNextEntry(jarEntry);
                        jarOut.write(originalBytes);
                        jarOut.closeEntry();
                        System.err.println("Fallback to original class successful: " + classNode.name);
                    } catch (Exception fallbackException) {
                        System.err.println("Fallback write failed for class: " + classNode.name);
                        fallbackException.printStackTrace();
                    }
                }
            }

            if (settings.isEnabledZipComment()) {
                jarOut.setComment(settings.getZipCommentText());
            }
        }
        System.out.println("JAR file written successfully");
    }

    private static boolean isSignatureEntry(String name) {
        String upper = name.toUpperCase();
        if (!upper.startsWith("META-INF/")) {
            return false;
        }
        return upper.endsWith(".SF") || upper.endsWith(".RSA")
                || upper.endsWith(".DSA") || upper.endsWith(".EC");
    }

    private void stripFrames(ClassNode classNode) {
        if (classNode.methods == null) {
            return;
        }
        for (MethodNode method : classNode.methods) {
            if (method.instructions != null) {
                org.objectweb.asm.tree.AbstractInsnNode[] insns = method.instructions.toArray();
                for (org.objectweb.asm.tree.AbstractInsnNode insn : insns) {
                    if (insn instanceof org.objectweb.asm.tree.FrameNode) {
                        method.instructions.remove(insn);
                    }
                }
            }
        }
    }

    private byte[] toByteArray(java.io.InputStream is) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        int nRead;
        byte[] data = new byte[16384];
        while ((nRead = is.read(data, 0, data.length)) != -1) {
            buffer.write(data, 0, nRead);
        }
        return buffer.toByteArray();
    }

    private void indexClasspath() {
        List<File> entries = new ArrayList<>();
        boolean explicitClasspath = settings.getClasspath() != null && !settings.getClasspath().isEmpty();
        if (settings.getClasspath() != null) {
            for (String spec : settings.getClasspath()) {
                addClasspathSpec(spec, entries);
            }
        }
        boolean siblingLibsFound = false;
        String systemClasspath = System.getProperty("java.class.path");
        if (systemClasspath != null) {
            for (String part : systemClasspath.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (!part.isEmpty()) {
                    entries.add(new File(part));
                }
            }
        }
        File input = new File(settings.getInputPath()).getAbsoluteFile();
        File parent = input.getParentFile();
        if (parent != null) {
            for (String sub : new String[]{"libs", "lib"}) {
                File dir = new File(parent, sub);
                if (dir.isDirectory()) {
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (File file : files) {
                            if (file.isFile() && file.getName().toLowerCase().endsWith(".jar")) {
                                entries.add(file);
                                siblingLibsFound = true;
                            }
                        }
                    }
                }
            }
        }
        for (File entry : entries) {
            addClasspathEntry(entry);
        }
        if (!explicitClasspath && !siblingLibsFound) {
            System.err.println("[WARN] No libraries specified (use --classpath or --libs). "
                    + "Stack map frame resolution may fall back to java/lang/Object for external classes.");
        }
    }

    private void addClasspathSpec(String spec, List<File> entries) {
        if (spec == null || spec.trim().isEmpty()) {
            return;
        }
        File direct = new File(spec);
        if (direct.exists()) {
            entries.add(direct);
            return;
        }
        for (String part : spec.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            if (part.isEmpty()) {
                continue;
            }
            if (part.endsWith("*")) {
                File dir = new File(part.substring(0, part.length() - 1));
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File file : files) {
                        if (file.isFile() && file.getName().toLowerCase().endsWith(".jar")) {
                            entries.add(file);
                        }
                    }
                }
            } else {
                entries.add(new File(part));
            }
        }
    }

    private void addClasspathEntry(File entry) {
        if (entry == null || !entry.exists()) {
            return;
        }
        if (entry.isDirectory()) {
            indexDirectory(entry);
            return;
        }
        String name = entry.getName().toLowerCase();
        if (name.endsWith(".jar") || name.endsWith(".zip")) {
            indexJar(entry);
        }
    }

    private void indexDirectory(File dir) {
        List<File> stack = new ArrayList<>();
        stack.add(dir);
        while (!stack.isEmpty()) {
            File current = stack.remove(stack.size() - 1);
            File[] files = current.listFiles();
            if (files == null) {
                continue;
            }
            for (File file : files) {
                if (file.isDirectory()) {
                    stack.add(file);
                } else if (file.getName().endsWith(".class")) {
                    String rel = dir.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
                    String internalName = rel.substring(0, rel.length() - 6);
                    classPathIndex.putIfAbsent(internalName, new ClassLocation(file, null, false));
                } else {
                    String lower = file.getName().toLowerCase();
                    if (lower.endsWith(".jar") || lower.endsWith(".zip")) {
                        indexJar(file);
                    }
                }
            }
        }
    }

    private void indexJar(File jar) {
        try (ZipFile zipFile = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.endsWith(".class")) {
                    continue;
                }
                if (name.startsWith("META-INF/") || name.endsWith("module-info.class")) {
                    continue;
                }
                String internalName = name.substring(0, name.length() - 6);
                classPathIndex.putIfAbsent(internalName, new ClassLocation(jar, name, true));
            }
        } catch (IOException ignored) {
        }
    }

    private byte[] loadExternalClassBytes(String internalName) {
        try (java.io.InputStream in = ClassLoader.getSystemResourceAsStream(internalName + ".class")) {
            if (in != null) {
                return toByteArray(in);
            }
        } catch (Exception ignored) {
        }
        ClassLocation location = classPathIndex.get(internalName);
        if (location == null) {
            return null;
        }
        try {
            if (!location.inZip) {
                return Files.readAllBytes(location.file.toPath());
            }
            String key = location.file.getAbsolutePath();
            ZipFile zipFile = openZipFiles.get(key);
            if (zipFile == null) {
                zipFile = new ZipFile(location.file);
                openZipFiles.put(key, zipFile);
            }
            ZipEntry entry = zipFile.getEntry(location.entryName);
            if (entry == null) {
                return null;
            }
            try (java.io.InputStream in = zipFile.getInputStream(entry)) {
                return toByteArray(in);
            }
        } catch (IOException ignored) {
            return null;
        }
    }

    private ClassInfo getClassInfo(String internalName) {
        if (internalName == null || internalName.startsWith("[")) {
            return null;
        }
        if ("java/lang/Object".equals(internalName)) {
            return new ClassInfo(null, Collections.emptyList());
        }
        ClassNode node = classes.get(internalName);
        if (node != null) {
            return new ClassInfo(node.superName, node.interfaces == null ? Collections.emptyList() : node.interfaces);
        }
        ClassInfo cached = classInfoCache.get(internalName);
        if (cached != null) {
            return cached;
        }
        if (missingClassInfo.contains(internalName)) {
            return null;
        }
        byte[] bytes = loadExternalClassBytes(internalName);
        if (bytes == null) {
            missingClassInfo.add(internalName);
            return null;
        }
        ClassInfo info = parseClassInfo(bytes);
        if (info == null) {
            missingClassInfo.add(internalName);
            return null;
        }
        classInfoCache.put(internalName, info);
        return info;
    }

    private ClassInfo parseClassInfo(byte[] bytes) {
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes))) {
            if (in.readInt() != 0xCAFEBABE) {
                return null;
            }
            in.readUnsignedShort();
            in.readUnsignedShort();
            int constantPoolCount = in.readUnsignedShort();
            Map<Integer, String> utf8 = new HashMap<>();
            Map<Integer, Integer> classNames = new HashMap<>();
            for (int i = 1; i < constantPoolCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> utf8.put(i, in.readUTF());
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                    case 5, 6 -> {
                        in.skipBytes(8);
                        i++;
                    }
                    case 7 -> classNames.put(i, in.readUnsignedShort());
                    case 8, 16, 19, 20 -> in.skipBytes(2);
                    case 15 -> in.skipBytes(3);
                    default -> {
                        return null;
                    }
                }
            }
            in.readUnsignedShort();
            in.readUnsignedShort();
            int superIndex = in.readUnsignedShort();
            String superName = null;
            if (superIndex != 0) {
                Integer nameIndex = classNames.get(superIndex);
                if (nameIndex != null) {
                    superName = utf8.get(nameIndex);
                }
            }
            int interfaceCount = in.readUnsignedShort();
            List<String> interfaces = new ArrayList<>(interfaceCount);
            for (int i = 0; i < interfaceCount; i++) {
                int ifaceIndex = in.readUnsignedShort();
                Integer nameIndex = classNames.get(ifaceIndex);
                if (nameIndex != null) {
                    String ifaceName = utf8.get(nameIndex);
                    if (ifaceName != null) {
                        interfaces.add(ifaceName);
                    }
                }
            }
            return new ClassInfo(superName, interfaces);
        } catch (Exception e) {
            return null;
        }
    }

    private void warnMissingType(String type) {
        if (missingTypeWarnings >= 10 || !warnedMissingTypes.add(type)) {
            return;
        }
        missingTypeWarnings++;
        System.err.println("[WARN] Could not resolve " + type
                + " for stack map frame computation; pass --classpath with dependency jars if verification fails");
    }

    private static final class ClassInfo {
        private final String superName;
        private final List<String> interfaces;

        private ClassInfo(String superName, List<String> interfaces) {
            this.superName = superName;
            this.interfaces = interfaces;
        }
    }

    private static final class ClassLocation {
        private final File file;
        private final String entryName;
        private final boolean inZip;

        private ClassLocation(File file, String entryName, boolean inZip) {
            this.file = file;
            this.entryName = entryName;
            this.inZip = inZip;
        }
    }

    private class CustomClassWriter extends ClassWriter {
        public CustomClassWriter(int flags) {
            super(flags);
        }

        @Override
        protected String getCommonSuperClass(String type1, String type2) {
            if (type1.equals(type2)) {
                return type1;
            }
            if (type1.equals("java/lang/Object") || type2.equals("java/lang/Object")) {
                return "java/lang/Object";
            }
            if (type1.startsWith("[") || type2.startsWith("[")) {
                return getCommonArrayType(type1, type2);
            }

            ClassInfo info1 = getClassInfo(type1);
            ClassInfo info2 = getClassInfo(type2);
            if (info1 == null || info2 == null) {
                warnMissingType(info1 == null ? type1 : type2);
                return "java/lang/Object";
            }

            if (isAssignableFrom(type1, type2)) {
                return type1;
            }
            if (isAssignableFrom(type2, type1)) {
                return type2;
            }

            String current = info1.superName;
            while (current != null && !current.equals("java/lang/Object")) {
                if (isAssignableFrom(current, type2)) {
                    return current;
                }
                ClassInfo currentInfo = getClassInfo(current);
                if (currentInfo == null) {
                    break;
                }
                current = currentInfo.superName;
            }

            Set<String> interfaces = new LinkedHashSet<>();
            collectInterfaces(type1, interfaces, new HashSet<>());
            for (String iface : interfaces) {
                if (isAssignableFrom(iface, type2)) {
                    return iface;
                }
            }

            return "java/lang/Object";
        }

        private String getCommonArrayType(String type1, String type2) {
            int dims1 = arrayDimensions(type1);
            int dims2 = arrayDimensions(type2);
            if (dims1 == dims2 && dims1 > 0
                    && type1.endsWith(";") && type2.endsWith(";")) {
                String element1 = type1.substring(dims1 + 1, type1.length() - 1);
                String element2 = type2.substring(dims2 + 1, type2.length() - 1);
                if (element1.equals(element2)) {
                    return type1;
                }
                String common = getCommonSuperClass(element1, element2);
                if (!common.equals("java/lang/Object")) {
                    return "[".repeat(dims1) + "L" + common + ";";
                }
            }
            return "java/lang/Object";
        }

        private int arrayDimensions(String type) {
            int count = 0;
            while (count < type.length() && type.charAt(count) == '[') {
                count++;
            }
            return count;
        }

        private boolean isAssignableFrom(String target, String type) {
            return isAssignableFrom(target, type, new HashSet<>());
        }

        private boolean isAssignableFrom(String target, String type, Set<String> visited) {
            if (type == null) {
                return false;
            }
            if (target.equals(type) || "java/lang/Object".equals(target)) {
                return true;
            }
            if (!visited.add(type)) {
                return false;
            }
            ClassInfo info = getClassInfo(type);
            if (info == null) {
                return false;
            }
            if (info.superName != null && isAssignableFrom(target, info.superName, visited)) {
                return true;
            }
            for (String iface : info.interfaces) {
                if (isAssignableFrom(target, iface, visited)) {
                    return true;
                }
            }
            return false;
        }

        private void collectInterfaces(String type, Set<String> result, Set<String> visited) {
            if (type == null || !visited.add(type)) {
                return;
            }
            ClassInfo info = getClassInfo(type);
            if (info == null) {
                return;
            }
            if (info.superName != null) {
                collectInterfaces(info.superName, result, visited);
            }
            for (String iface : info.interfaces) {
                if (result.add(iface)) {
                    collectInterfaces(iface, result, visited);
                }
            }
        }
    }
}

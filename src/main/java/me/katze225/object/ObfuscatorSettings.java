package me.katze225.object;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class ObfuscatorSettings {
    private int namesLength;

    // files
    private String inputPath;
    private String outputPath;

    // transformers
    private boolean enabledNumbers;
    private boolean enabledString;
    private boolean enabledBoolean;
    private boolean enabledFlow;
    private boolean enabledDispatcher;
    private boolean enabledShuffle;
    private boolean enabledFieldAccess;
    private boolean enabledTrash;
    private boolean enabledExpression;
    private boolean enabledZipComment;
    private String zipCommentText;

    // null means a random seed
    private Long seed;

    // extra jars/directories used to resolve class hierarchy for stack map frames
    private java.util.List<String> classpath;
}

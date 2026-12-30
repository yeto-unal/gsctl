package io.github.yetounal.gsctl.cli;

import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.config.ConfigValidator;
import io.github.yetounal.gsctl.config.ValidationIssue;
import io.github.yetounal.gsctl.config.ValidationResult;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.concurrent.Callable;

@Command(name = "validate", description = "Validate declarative YAML configuration, env variables, and SLD styles")
public class ValidateCommand implements Callable<Integer> {

    @Spec
    CommandSpec spec;

    @Option(names = {"-f", "--file"}, required = true, description = "Path to geoserver.yaml configuration file")
    Path configFile;

    @Override
    public Integer call() {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();
        try {
            ConfigLoader loader = new ConfigLoader();
            ConfigLoader.LoadedConfig loaded = loader.load(configFile);
            ValidationResult result = new ConfigValidator().validate(loaded);

            for (ValidationIssue issue : result.issues()) {
                PrintWriter target = issue.severity() == ValidationIssue.Severity.ERROR ? err : out;
                target.printf("[%s] %s: %s%n", issue.severity(), issue.path(), issue.message());
            }

            if (result.isValid()) {
                out.printf("Configuration '%s' is valid (%d workspace(s), %d warning(s)).%n",
                        configFile.getFileName(), loaded.config().workspaces().size(), result.warnings().size());
                return 0;
            }
            err.printf("Validation failed with %d error(s).%n", result.errors().size());
            return 1;
        } catch (Exception e) {
            err.println("Error loading configuration: " + e.getMessage());
            return 1;
        }
    }
}

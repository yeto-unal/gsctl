package io.github.yetounal.gsctl.cli;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.config.ConfigValidator;
import io.github.yetounal.gsctl.config.ValidationIssue;
import io.github.yetounal.gsctl.config.ValidationResult;
import io.github.yetounal.gsctl.diff.ExecutionPlan;
import io.github.yetounal.gsctl.diff.PlanDiffer;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.concurrent.Callable;

@Command(name = "drift", description = "Detect configuration drift for CI/CD (exit 0 = in sync, 2 = drift detected, 1 = error)")
public class DriftCommand implements Callable<Integer> {

    public static final int EXIT_IN_SYNC = 0;
    public static final int EXIT_ERROR = 1;
    public static final int EXIT_DRIFT_DETECTED = 2;

    @Spec
    CommandSpec spec;

    @Mixin
    GeoServerOptions gsOptions;

    @Option(names = {"-f", "--file"}, required = true, description = "Path to geoserver.yaml configuration file")
    Path configFile;

    @Option(names = {"--prune"}, description = "Treat undeclared remote resources as drift")
    boolean prune;

    @Option(names = {"-o", "--output"}, defaultValue = "text", description = "Output format: text | json")
    String outputFormat;

    @Option(names = {"--no-color"}, description = "Disable ANSI color output")
    boolean noColor;

    @Override
    public Integer call() {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();
        try {
            ConfigLoader.LoadedConfig loaded = new ConfigLoader().load(configFile);
            ValidationResult validation = new ConfigValidator().validate(loaded);
            if (!validation.isValid()) {
                for (ValidationIssue error : validation.errors()) {
                    err.printf("[ERROR] %s: %s%n", error.path(), error.message());
                }
                return EXIT_ERROR;
            }

            GeoServerClient client = gsOptions.createClient();
            ExecutionPlan plan = new PlanDiffer().plan(loaded.config(), client, prune);

            if ("json".equalsIgnoreCase(outputFormat)) {
                PlanRenderer.renderJson(plan, out);
            } else {
                PlanRenderer.renderText(plan, out, !noColor);
            }
            return plan.isEmpty() ? EXIT_IN_SYNC : EXIT_DRIFT_DETECTED;
        } catch (Exception e) {
            err.println("Drift check failed: " + e.getMessage());
            return EXIT_ERROR;
        }
    }
}

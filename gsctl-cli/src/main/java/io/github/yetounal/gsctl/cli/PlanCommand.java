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

@Command(name = "plan", description = "Show declarative diff between geoserver.yaml and live GeoServer")
public class PlanCommand implements Callable<Integer> {

    @Spec
    CommandSpec spec;

    @Mixin
    GeoServerOptions gsOptions;

    @Option(names = {"-f", "--file"}, required = true, description = "Path to geoserver.yaml configuration file")
    Path configFile;

    @Option(names = {"--prune"}, description = "Include deletions for remote resources not declared in YAML")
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
                return 1;
            }

            GeoServerClient client = gsOptions.createClient();
            ExecutionPlan plan = new PlanDiffer().plan(loaded.config(), client, prune);

            if ("json".equalsIgnoreCase(outputFormat)) {
                PlanRenderer.renderJson(plan, out);
            } else {
                PlanRenderer.renderText(plan, out, !noColor);
            }
            return 0;
        } catch (Exception e) {
            err.println("Plan failed: " + e.getMessage());
            return 1;
        }
    }
}

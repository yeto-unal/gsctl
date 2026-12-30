package io.github.yetounal.gsctl.cli;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.config.ConfigValidator;
import io.github.yetounal.gsctl.config.ValidationIssue;
import io.github.yetounal.gsctl.config.ValidationResult;
import io.github.yetounal.gsctl.diff.ExecutionPlan;
import io.github.yetounal.gsctl.diff.PlanDiffer;
import io.github.yetounal.gsctl.engine.ApplyEngine;
import io.github.yetounal.gsctl.engine.ApplyResult;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.concurrent.Callable;

@Command(name = "apply", description = "Apply declarative geoserver.yaml changes idempotently to GeoServer")
public class ApplyCommand implements Callable<Integer> {

    @Spec
    CommandSpec spec;

    @Mixin
    GeoServerOptions gsOptions;

    @Option(names = {"-f", "--file"}, required = true, description = "Path to geoserver.yaml configuration file")
    Path configFile;

    @Option(names = {"--prune"}, description = "Delete remote resources not declared in YAML")
    boolean prune;

    @Option(names = {"--dry-run"}, description = "Compute and print plan without mutating GeoServer")
    boolean dryRun;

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

            PlanRenderer.renderText(plan, out, !noColor);
            if (plan.isEmpty()) {
                return 0;
            }
            if (dryRun) {
                out.println("(dry-run) No changes were applied.");
                return 0;
            }

            out.println("Applying changes...");
            ApplyResult result = new ApplyEngine().apply(plan, client, false,
                    change -> out.printf("  [OK] %-6s %s%n", change.type().name().toLowerCase(), change.id().displayId()));

            for (ApplyResult.Failure failure : result.failures()) {
                err.printf("  [FAIL] %s: %s%n", failure.change().id().displayId(), failure.errorMessage());
            }

            out.printf("Apply complete: %d succeeded, %d failed.%n",
                    result.applied().size(), result.failures().size());
            return result.isSuccess() ? 0 : 1;
        } catch (Exception e) {
            err.println("Apply failed: " + e.getMessage());
            return 1;
        }
    }
}

package com.wf.wfmedical.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.wf.wfmedical",
        importOptions = {ImportOption.DoNotIncludeTests.class, ImportOption.DoNotIncludeJars.class})
class WflibApiBoundaryTest {
    @ArchTest
    static final ArchRule wflibApiOnly = noClasses().should()
            .dependOnClassesThat(resideInAPackage("com.wf.wflib..").and(not(resideInAnyPackage("com.wf.wflib..api..", "com.wf.wflib.platform.ids", "com.wf.wflib.platform.nbt"))))
            .because("dependents consume wflib api only");
}

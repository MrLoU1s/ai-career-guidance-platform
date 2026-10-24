package com.careerguidance.backend.interest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.careerguidance.backend.RealDatasets;
import com.careerguidance.backend.knowledge.Csv;

/** What O*NET says each career's occupation is like (Decision 83(b)), read from the generated file the backend loads at start-up. */
class OccupationInterestsTest {

    @Test
    void theRealFileGivesSoftwareDevelopersAsInvestigativeThenConventional() {
        OccupationInterests occupations = OccupationInterests.load(RealDatasets.DIR);

        OccupationInterests.Occupation developer = occupations.of("C001");
        assertThat(developer.soc()).isEqualTo("15-1252.00");
        assertThat(developer.socTitle()).isEqualTo("Software Developers");
        // R I A S E C, as O*NET 31.0 prints them
        assertThat(developer.ratings()).containsExactly(3.61, 6.05, 2.37, 1.81, 1.87, 5.62);
        assertThat(developer.highPoints()).containsExactly(InterestType.INVESTIGATIVE, InterestType.CONVENTIONAL);
    }

    @Test
    void everyRowIsAnActiveCareerWithSixRatingsInRangeAndAtLeastOneHighPointAndNoneIsFlat() throws IOException {
        Set<String> active = Csv.read(Files.readString(RealDatasets.DIR.resolve("careers.csv"))).stream()
                .filter(row -> "active".equals(row.get("status"))).map(row -> row.get("career_id")).collect(Collectors.toSet());
        OccupationInterests occupations = OccupationInterests.load(RealDatasets.DIR);

        assertThat(occupations.all()).isNotEmpty();
        for (OccupationInterests.Occupation occupation : occupations.all()) {
            assertThat(active).as(occupation.careerId() + " is an active career").contains(occupation.careerId());
            assertThat(occupation.ratings()).hasSize(6);
            assertThat(java.util.Arrays.stream(occupation.ratings())).allMatch(rating -> rating >= 1 && rating <= 7);
            assertThat(occupation.highPoints()).isNotEmpty().hasSizeLessThanOrEqualTo(3);
            // a flat profile has no shape, so it could not be compared with a student's
            assertThat(java.util.Arrays.stream(occupation.ratings()).distinct().count()).isGreaterThan(1);
        }
        // the careers whose skills come from one occupation (Decision 83(b)); a career with no occupation of its own has no row
        assertThat(occupations.all().size()).isLessThanOrEqualTo(active.size());
    }

    /**
     * Decision 89(f): Special Needs Teacher merges four O*NET occupations, so it has a row of its own, the mean of theirs, whose codes are
     * joined by "+" and whose title says how many occupations it lists separately; the reason then says "occupations" in the plural.
     */
    @Test
    void aCareerMergedFromSeveralOccupationsHasARowOfItsOwn() {
        OccupationInterests.Occupation teacher = OccupationInterests.load(RealDatasets.DIR).of("C036");

        assertThat(teacher).isNotNull();
        assertThat(teacher.merged()).isTrue();
        assertThat(teacher.soc()).isEqualTo("25-2055.00+25-2051.00+25-2057.00+25-2056.00");
        assertThat(teacher.socTitle()).isEqualTo("Special Education Teachers, 4 occupations it lists separately");
        // Social is the one type every merged occupation names as a high point
        assertThat(teacher.highPoints()).containsExactly(InterestType.SOCIAL);
        assertThat(teacher.ratings()).hasSize(6);
        // and a career from one occupation is not merged
        assertThat(OccupationInterests.load(RealDatasets.DIR).of("C001").merged()).isFalse();
    }

    @Test
    void aCareerWithNoOccupationOfItsOwnHasNone() {
        assertThat(OccupationInterests.load(RealDatasets.DIR).of("C999")).isNull();
    }

    @Test
    void aFileWithARepeatedCareerOrNoHighPointStopsTheBackend(@TempDir Path dir) throws IOException {
        String header = "career_id,soc,soc_title,oi_r,oi_i,oi_a,oi_s,oi_e,oi_c,ih1,ih2,ih3\n";
        String row = "C001,15-1252.00,Software Developers,3.61,6.05,2.37,1.81,1.87,5.62,I,C,\n";

        Files.writeString(dir.resolve(OccupationInterests.FILE), header + row + row);
        assertThatThrownBy(() -> OccupationInterests.load(dir)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("appears twice");

        Files.writeString(dir.resolve(OccupationInterests.FILE),
                header + "C001,15-1252.00,Software Developers,3.61,6.05,2.37,1.81,1.87,5.62,,,\n");
        assertThatThrownBy(() -> OccupationInterests.load(dir)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no high-point code");
    }
}

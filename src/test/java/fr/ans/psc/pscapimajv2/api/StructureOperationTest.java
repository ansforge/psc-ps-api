/**
 * Copyright (C) 2022-2023 Agence du Numérique en Santé (ANS) (https://esante.gouv.fr)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package fr.ans.psc.pscapimajv2.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.restdocs.mockmvc.MockMvcRestDocumentation.documentationConfiguration;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.restdocs.RestDocumentationContextProvider;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import fr.ans.psc.model.PmStructure;
import fr.ans.psc.service.StructureIndexService;

public class StructureOperationTest extends BaseOperationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private StructureIndexService structureIndexService;

    @BeforeEach
    public void setUp(WebApplicationContext context, RestDocumentationContextProvider restDocProvider) {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(documentationConfiguration(restDocProvider))
                .build();
        mongoTemplate.dropCollection("ps");
        mongoTemplate.dropCollection(PmStructure.COLLECTION);
    }

    // ------------------------------------------------------------------ lecture (index déjà construit)

    @Test
    @DisplayName("GET /v2/structure : cherche dans tous les identifiants, FINESS d'abord, limit")
    void findByIdentifier() throws Exception {
        insertIndexed(
                pm("R10100000216844", "3", "26750045200201", "PHARMACIE BICHAT", "75018", "75118", "SA33", 50,
                        "26750045200201"),
                pm("F750100232", "1", "750100232", "GHU APHP NUP SITE BICHAT C BERNARD", "75877", "75118", "SA01", 3724,
                        "750100232", "26750045200201", "750712184"),
                pm("F750100273", "1", "750100273", "GHU APHP SITE LARIBOISIERE", "75475", "75110", "SA01", 2000,
                        "750100273", "750712184"));

        mockMvc.perform(get("/api/v2/structure").param("identifier", "26750045200201"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].identifierType").value("1"))
                .andExpect(jsonPath("$[0].identifier").value("750100232"))
                .andExpect(jsonPath("$[0].structureTechnicalId").value("F750100232"))
                .andExpect(jsonPath("$[0].legalEstablishmentFINESS").value("750712184"))
                .andExpect(jsonPath("$[0].ids").doesNotExist())
                .andExpect(jsonPath("$[1].identifierType").value("3"));

        // FINESS EJ : les 2 sites, celui qui a le plus de situations d'abord
        mockMvc.perform(get("/api/v2/structure").param("identifier", "750712184").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].identifier").value("750100232"));

        mockMvc.perform(get("/api/v2/structure").param("identifier", "999999999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v2/structure").param("identifier", " "))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /v2/structure/search : tous les mots, casse et accents ignorés, filtres secteur et code postal")
    void searchByName() throws Exception {
        insertIndexed(
                pm("F750100232", "1", "750100232", "GHU APHP NUP SITE BICHAT C BERNARD", "75877", "75118", "SA01", 3724,
                        "750100232"),
                pm("C43257898700039", "3", "43257898700039", "CENTRE DE PATHOLOGIE BICHAT", "75018", "75118", "SA33",
                        2, "43257898700039"),
                pm("F750100208", "1", "750100208", "HÔPITAL SAINT-LOUIS", "75475", "75110", "SA01", 1500,
                        "750100208"),
                pm("F690000880", "1", "690000880", "HOPITAL EDOUARD HERRIOT", "69437", "69383", "SA01", 1800,
                        "690000880"));

        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", "bichat"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].identifier").value("750100232"))
                .andExpect(jsonPath("$[1].identifier").value("43257898700039"));

        // tous les mots (ET), accents et casse ignorés
        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", "hopital saint louis"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].legalCommercialName").value("HÔPITAL SAINT-LOUIS"));

        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", "Hôpital"))
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", "hopital")
                .param("postalCode", "69"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].identifier").value("690000880"));

        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", "bichat")
                .param("activitySectorCode", "SA33"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].activitySectorCode").value("SA33"));

        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", "bichat lariboisiere"))
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v2/structure/search").param("legalCommercialName", ""))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /v2/structure/rebuild : 202, reconstruction en tâche de fond")
    void rebuildEndpoint() throws Exception {
        mockMvc.perform(post("/api/v2/structure/rebuild")).andExpect(status().isAccepted());
        awaitRebuildEnd();
    }

    // ------------------------------------------------------------------ reconstruction depuis ps

    @Test
    @DisplayName("Reconstruction : type + identifiant, variantes distinctes si SIRET / EJ / code postal diffèrent")
    void rebuildFromPs() {
        assumeTrue(mongoAtLeast(4, 2), "agrégation de reconstruction : MongoDB 4.2 minimum");

        Document bichat = structure("F750100232", "1750100232", "750100232", "26750045200201", "", "750712184",
                "GHU APHP NUP SITE BICHAT C BERNARD", "75877", "75118");
        Document bichatOldName = structure("F750100232", "1750100232", "750100232", "26750045200201", "",
                "750712184", "HOPITAL BICHAT", "75877", "75118");
        // doublon C / R d'une même entreprise (même SIRET) : R a plus de situations et un code commune
        Document pathoC = structure("C43257898700039", "343257898700039", "", "43257898700039", "", "",
                "CENTRE DE PATHOLOGIE BICHAT", "75018", "");
        Document pathoR = structure("R10100000216844", "343257898700039", "", "43257898700039", "432578987", "",
                "CENTRE DE PATHOLOGIE BICHAT", "75018", "75118");
        // sans ancien identifiant ni FINESS ni SIRET : id technique sans sa 1re lettre, type 4
        Document cabinet = structure("R10000001234567", "", "", "", "", "", "CABINET DU DR MARTIN", "69003", "69383");
        // même structureTechnicalId, 2 SIRET et 2 codes postaux, à égalité : 2 structures
        Document sanofi131 = structure("R10100000029621", "334950537000131", "", "34950537000131", "", "",
                "SANOFI PASTEUR", "69007", "69387");
        Document sanofi073 = structure("R10100000029621", "334950537000073", "", "34950537000073", "", "",
                "SANOFI PASTEUR", "69367", "69387");
        // même FINESS site, 2 EJ (changement de gestionnaire) : 2 structures
        Document hmepA = structure("F750032229", "1750032229", "750032229", "34878236800040", "", "750827933",
                "HOPITAL MERE ENFANT DE L EST PARISIEN", "75011", "75111");
        Document hmepB = structure("F750032229", "1750032229", "750032229", "78480968300799", "", "750712341",
                "HOPITAL MERE ENFANT DE L EST PARISIEN", "75011", "75111");

        mongoTemplate.getCollection("ps").insertMany(Arrays.asList(
                ps("810000000001", situation(bichat, "SA01"), situation(bichat, "SA01")),
                ps("810000000002", situation(bichat, "SA01"), situation(bichatOldName, "SA01")),
                ps("810000000003", situation(pathoC, "SA33")),
                ps("810000000004", situation(pathoR, "SA33")),
                ps("810000000005", situation(pathoR, "SA33"), situation(cabinet, "SA07")),
                ps("810000000006"),
                ps("810000000008", situation(sanofi131, "SA07"), situation(hmepA, "SA30")),
                ps("810000000009", situation(sanofi073, "SA07"), situation(hmepB, "SA30")),
                new Document("_id", "810000000007").append("nationalId", "810000000007")));

        long count = structureIndexService.rebuild();

        assertThat(count).isEqualTo(7);
        PmStructure gh = byTechnicalId("F750100232").get(0);
        assertThat(gh.getId()).isEqualTo("1|750100232|26750045200201|750712184|75877");
        assertThat(gh.getIdentifierType()).isEqualTo("1");
        assertThat(gh.getIdentifier()).isEqualTo("750100232");
        assertThat(gh.getTypeRank()).isEqualTo(1);
        assertThat(gh.getLegalCommercialName()).isEqualTo("GHU APHP NUP SITE BICHAT C BERNARD");
        assertThat(gh.getNbSituations()).isEqualTo(4);
        assertThat(gh.getActivitySectorCode()).isEqualTo("SA01");
        assertThat(gh.getIds()).containsExactlyInAnyOrder("750100232", "26750045200201", "750712184");
        assertThat(gh.getBuiltAt()).isNotNull();

        assertThat(byTechnicalId("C43257898700039")).isEmpty();
        PmStructure patho = byTechnicalId("R10100000216844").get(0);
        assertThat(patho.getIdentifierType()).isEqualTo("3");
        assertThat(patho.getIdentifier()).isEqualTo("43257898700039");
        assertThat(patho.getCommuneCode()).isEqualTo("75118");
        assertThat(patho.getNbSituations()).isEqualTo(3); // situations de C et de R
        assertThat(patho.getIds()).containsExactlyInAnyOrder("43257898700039", "432578987");

        PmStructure cab = byTechnicalId("R10000001234567").get(0);
        assertThat(cab.getIdentifierType()).isEqualTo("4");
        assertThat(cab.getIdentifier()).isEqualTo("10000001234567");
        assertThat(cab.getActivitySectorCode()).isEqualTo("SA07");

        // chaque SIRET de SANOFI PASTEUR retrouve toujours sa propre structure
        assertThat(structureIndexService.findByIdentifier("34950537000131", null))
                .extracting(PmStructure::getSiteSIRET, PmStructure::getPostalCode)
                .containsExactly(tuple("34950537000131", "69007"));
        assertThat(structureIndexService.findByIdentifier("34950537000073", null))
                .extracting(PmStructure::getSiteSIRET, PmStructure::getPostalCode)
                .containsExactly(tuple("34950537000073", "69367"));
        // le FINESS site renvoie les 2 EJ, dans un ordre stable ; chaque EJ ne renvoie que la sienne
        assertThat(structureIndexService.findByIdentifier("750032229", null))
                .extracting(PmStructure::getLegalEstablishmentFINESS).containsExactly("750827933", "750712341");
        assertThat(structureIndexService.findByIdentifier("750827933", null))
                .extracting(PmStructure::getSiteSIRET).containsExactly("34878236800040");

        List<String> indexes = new ArrayList<>();
        mongoTemplate.indexOps(PmStructure.COLLECTION).getIndexInfo().forEach(i -> indexes.add(i.getName()));
        assertThat(indexes).contains("structure_ids", "structure_identifier", "structure_name_text")
                .doesNotContain("structure_identifier_uidx");

        // 2e passage : la collection est remplacée, index conservés
        assertThat(structureIndexService.rebuild()).isEqualTo(7);
        assertThat(structureIndexService.findByIdentifier("432578987", null)).extracting(PmStructure::getIdentifier)
                .containsExactly("43257898700039");
    }

    @Test
    @DisplayName("Reconstruction : l'index unique d'une version précédente est supprimé avant $out")
    void rebuildDropsObsoleteUniqueIndex() {
        assumeTrue(mongoAtLeast(4, 2), "agrégation de reconstruction : MongoDB 4.2 minimum");
        mongoTemplate.indexOps(PmStructure.COLLECTION).ensureIndex(new Index().on("identifierType", Sort.Direction.ASC)
                .on("identifier", Sort.Direction.ASC).unique().named("structure_identifier_uidx"));
        Document a = structure("F750032229", "1750032229", "750032229", "34878236800040", "", "750827933", "HMEP",
                "75011", "75111");
        Document b = structure("F750032229", "1750032229", "750032229", "78480968300799", "", "750712341", "HMEP",
                "75011", "75111");
        mongoTemplate.getCollection("ps").insertOne(ps("810000000010", situation(a, "SA30"), situation(b, "SA30")));

        assertThat(structureIndexService.rebuild()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ outils

    private List<PmStructure> byTechnicalId(String technicalId) {
        return mongoTemplate.find(Query.query(Criteria.where("structureTechnicalId").is(technicalId)),
                PmStructure.class);
    }

    private void insertIndexed(PmStructure... structures) {
        Arrays.stream(structures).forEach(mongoTemplate::insert);
        structureIndexService.ensureIndexes();
    }

    private static PmStructure pm(String technicalId, String type, String identifier, String name, String postalCode,
            String communeCode, String sector, int nbSituations, String... ids) {
        PmStructure s = new PmStructure();
        s.setId(type + "|" + identifier);
        s.setStructureTechnicalId(technicalId);
        s.setIdentifierType(type);
        s.setIdentifier(identifier);
        s.setTypeRank(Integer.valueOf(type));
        s.setIds(Arrays.asList(ids));
        s.setLegalEstablishmentFINESS(technicalId.equals("F750100232") ? "750712184" : "");
        s.setLegalCommercialName(name);
        s.setPostalCode(postalCode);
        s.setCommuneCode(communeCode);
        s.setActivitySectorCode(sector);
        s.setNbSituations(nbSituations);
        return s;
    }

    private static Document structure(String technicalId, String oldId, String finess, String siret, String siren,
            String ej, String name, String postalCode, String communeCode) {
        return new Document(Map.of("structureTechnicalId", technicalId, "oldStructureId", oldId, "siteFINESS", finess,
                "siteSIRET", siret, "siteSIREN", siren, "legalEstablishmentFINESS", ej, "legalCommercialName", name,
                "postalCode", postalCode, "communeCode", communeCode, "phone", "0102030405"));
    }

    private static Document situation(Document structure, String sector) {
        return new Document("activitySectorCode", sector).append("structure", structure);
    }

    private static Document ps(String nationalId, Document... situations) {
        return new Document("_id", nationalId).append("nationalId", nationalId).append("professions",
                List.of(new Document("code", "10").append("workSituations", Arrays.asList(situations))));
    }

    private boolean mongoAtLeast(int major, int minor) {
        String version = mongoTemplate.executeCommand(new Document("buildInfo", 1)).getString("version");
        String[] parts = version.split("\\.");
        int maj = Integer.parseInt(parts[0]);
        return maj > major || (maj == major && Integer.parseInt(parts[1]) >= minor);
    }

    private void awaitRebuildEnd() throws InterruptedException {
        for (int i = 0; i < 100 && structureIndexService.isRunning(); i++) {
            Thread.sleep(100);
        }
        assertThat(structureIndexService.isRunning()).isFalse();
    }
}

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
package fr.ans.psc.service;

import static java.util.Arrays.asList;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.annotation.PreDestroy;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexField;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.index.TextIndexDefinition;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.TextCriteria;
import org.springframework.stereotype.Service;

import fr.ans.psc.model.PmStructure;
import lombok.extern.slf4j.Slf4j;

/**
 * Index des structures (personnes morales) de l'API PM : collection {@code structure}, reconstruite en entier
 * depuis {@code ps}.
 *
 * <ul>
 * <li>type + identifiant tirés de oldStructureId ({@code 1}+FINESS, {@code 3}+SIRET, {@code 4}+RPPS rang),
 * sinon FINESS site › SIRET site › structureTechnicalId sans sa première lettre ;</li>
 * <li>une structure par type + identifiant + SIRET site + FINESS EJ + code postal : deux variantes d'un même
 * identifiant qui diffèrent sur l'un de ces champs donnent deux structures (chacune retrouvable par ses
 * identifiants) ; les variantes qui ne diffèrent que par la raison sociale, le code commune, le secteur,
 * le SIREN ou le structureTechnicalId (doublons C/R) sont fusionnées, et on affiche la plus fréquente ;</li>
 * <li>l'ordre est total : le résultat ne dépend jamais de l'ordre de lecture des documents.</li>
 * </ul>
 * La collection est remplacée d'un coup ({@code $out}) : jamais à moitié remplie, index conservés.
 */
@Service
@Slf4j
public class StructureIndexService {

	public static final int DEFAULT_LIMIT = 20;
	public static final int MAX_LIMIT = 100;

	static final String TEXT_INDEX_NAME = "structure_name_text";
	static final String OBSOLETE_UNIQUE_INDEX = "structure_identifier_uidx";

	private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
	private static final Sort RESULT_SORT = Sort.by(Sort.Order.asc("typeRank"), Sort.Order.desc("nbSituations"),
			Sort.Order.asc("_id"));

	private final MongoTemplate mongoTemplate;
	private final AtomicBoolean running = new AtomicBoolean(false);
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "structure-rebuild");
		t.setDaemon(true);
		return t;
	});

	public StructureIndexService(MongoTemplate mongoTemplate) {
		this.mongoTemplate = mongoTemplate;
	}

	@PreDestroy
	void shutdown() {
		executor.shutdownNow();
	}

	/**
	 * Lance la reconstruction en tâche de fond.
	 *
	 * @return false si une reconstruction est déjà en cours (rien n'est lancé)
	 */
	public boolean triggerRebuild() {
		if (!running.compareAndSet(false, true)) {
			return false;
		}
		executor.submit(() -> {
			try {
				doRebuild();
			} catch (Exception e) {
				log.error("Échec de la reconstruction de la collection structure", e);
			} finally {
				running.set(false);
			}
		});
		return true;
	}

	/**
	 * Reconstruit la collection et ses index, de façon synchrone.
	 *
	 * @return le nombre de structures
	 * @throws IllegalStateException si une reconstruction est déjà en cours
	 */
	public long rebuild() {
		if (!running.compareAndSet(false, true)) {
			throw new IllegalStateException("Reconstruction de la collection structure déjà en cours");
		}
		try {
			return doRebuild();
		} finally {
			running.set(false);
		}
	}

	public boolean isRunning() {
		return running.get();
	}

	private long doRebuild() {
		long start = System.currentTimeMillis();
		log.info("Reconstruction de la collection structure depuis ps…");
		dropObsoleteIndexes();
		mongoTemplate.getCollection("ps").aggregate(pipeline()).allowDiskUse(true).toCollection();
		ensureIndexes();
		long count = mongoTemplate.getCollection(PmStructure.COLLECTION).estimatedDocumentCount();
		log.info("Collection structure reconstruite : {} structures en {} s", count,
				(System.currentTimeMillis() - start) / 1000);
		return count;
	}

	/**
	 * Avant {@code $out} : une version précédente imposait un seul document par type + identifiant ; cet index
	 * unique, conservé par {@code $out}, ferait échouer la reconstruction.
	 */
	private void dropObsoleteIndexes() {
		IndexOperations ops = mongoTemplate.indexOps(PmStructure.COLLECTION);
		for (IndexInfo info : ops.getIndexInfo()) {
			if (OBSOLETE_UNIQUE_INDEX.equals(info.getName())) {
				log.info("Suppression de l'index {} de structure", info.getName());
				ops.dropIndex(info.getName());
			}
		}
	}

	/** Index de la collection ; idempotent ($out conserve les index d'une collection existante). */
	public void ensureIndexes() {
		IndexOperations ops = mongoTemplate.indexOps(PmStructure.COLLECTION);
		// une collection n'a qu'un index texte : on retire celui d'un ancien script (extract-structures.js)
		for (IndexInfo info : ops.getIndexInfo()) {
			if (info.getIndexFields().stream().anyMatch(IndexField::isText) && !TEXT_INDEX_NAME.equals(info.getName())) {
				log.info("Suppression de l'ancien index texte {} de structure", info.getName());
				ops.dropIndex(info.getName());
			}
		}
		ops.ensureIndex(new Index().on("ids", Sort.Direction.ASC).named("structure_ids"));
		ops.ensureIndex(new Index().on("identifierType", Sort.Direction.ASC).on("identifier", Sort.Direction.ASC)
				.named("structure_identifier"));
		ops.ensureIndex(new TextIndexDefinition.TextIndexDefinitionBuilder().onField("legalCommercialName")
				.withDefaultLanguage("french").named(TEXT_INDEX_NAME).build());
		ops.ensureIndex(new Index().on("activitySectorCode", Sort.Direction.ASC).named("structure_sector"));
		ops.ensureIndex(new Index().on("postalCode", Sort.Direction.ASC).named("structure_postal_code"));
		ops.ensureIndex(new Index().on("typeRank", Sort.Direction.ASC).on("nbSituations", Sort.Direction.DESC)
				.named("structure_sort"));
	}

	/** Structures dont un des identifiants vaut {@code identifier}. */
	public List<PmStructure> findByIdentifier(String identifier, Integer limit) {
		Query query = Query.query(Criteria.where("ids").is(identifier.trim())).with(RESULT_SORT)
				.limit(clampLimit(limit));
		return mongoTemplate.find(query, PmStructure.class);
	}

	/**
	 * Structures dont la raison sociale contient tous les mots de {@code legalCommercialName} (casse et accents
	 * ignorés), filtrées sur le secteur d'activité et le début du code postal.
	 */
	public List<PmStructure> searchByName(String legalCommercialName, String activitySectorCode,
			String postalCodePrefix, Integer limit) {
		List<String> words = words(legalCommercialName);
		if (words.isEmpty()) {
			return List.of();
		}
		// chaque mot entre guillemets : la structure doit les contenir tous (sans guillemets ce serait OU)
		TextCriteria text = TextCriteria.forLanguage("french");
		words.forEach(text::matchingPhrase);
		Query query = Query.query(text);
		if (activitySectorCode != null && !activitySectorCode.isBlank()) {
			query.addCriteria(Criteria.where("activitySectorCode").is(activitySectorCode.trim()));
		}
		if (postalCodePrefix != null && !postalCodePrefix.isBlank()) {
			query.addCriteria(Criteria.where("postalCode").regex("^" + Pattern.quote(postalCodePrefix.trim())));
		}
		return mongoTemplate.find(query.with(RESULT_SORT).limit(clampLimit(limit)), PmStructure.class);
	}

	static List<String> words(String text) {
		if (text == null) {
			return List.of();
		}
		return NOT_WORD.splitAsStream(text).filter(w -> !w.isEmpty()).map(String::toLowerCase).distinct()
				.collect(Collectors.toList());
	}

	static int clampLimit(Integer limit) {
		if (limit == null) {
			return DEFAULT_LIMIT;
		}
		return Math.max(1, Math.min(MAX_LIMIT, limit));
	}

	// ---------------------------------------------------------------------------------------------------
	// Pipeline de reconstruction (aussi dans extract-structures.js, à la racine du projet SEC-PSC)
	// ---------------------------------------------------------------------------------------------------

	static List<Document> pipeline() {
		List<Document> p = new ArrayList<>();
		p.add(new Document("$match",
				new Document("professions.workSituations.structure.structureTechnicalId", new Document("$gt", ""))));
		p.add(new Document("$project", new Document("_id", 0).append("p", "$professions")));
		p.add(new Document("$unwind", "$p"));
		p.add(new Document("$unwind", "$p.workSituations"));
		p.add(new Document("$project", new Document("s", "$p.workSituations.structure").append("sector",
				"$p.workSituations.activitySectorCode")));
		p.add(new Document("$match", new Document("s.structureTechnicalId", new Document("$gt", ""))));
		// variante = champs utiles, sans contacts ni adresse détaillée
		p.add(new Document("$project", new Document("_id", 0)
				.append("technicalId", str("$s.structureTechnicalId"))
				.append("oldId", str("$s.oldStructureId"))
				.append("siteFINESS", str("$s.siteFINESS"))
				.append("siteSIRET", str("$s.siteSIRET"))
				.append("siteSIREN", str("$s.siteSIREN"))
				.append("legalEstablishmentFINESS", str("$s.legalEstablishmentFINESS"))
				.append("legalCommercialName", str("$s.legalCommercialName"))
				.append("postalCode", str("$s.postalCode"))
				.append("communeCode", str("$s.communeCode"))
				.append("activitySectorCode", str("$sector"))));
		// variantes distinctes, avec leur nombre de situations
		p.add(new Document("$group", new Document("_id", "$$ROOT").append("n", new Document("$sum", 1))));
		p.add(new Document("$replaceWith", new Document("$mergeObjects", asList("$_id", new Document("n", "$n")))));
		// type + identifiant de chaque variante
		p.add(new Document("$set", new Document("oldOk",
				new Document("$regexMatch", new Document("input", "$oldId").append("regex", "^[134].")))));
		p.add(new Document("$set", new Document()
				.append("identifierType", new Document("$switch", new Document("branches", asList(
						branch("$oldOk", new Document("$substrCP", asList("$oldId", 0, 1))),
						branch(notEmpty("$siteFINESS"), "1"),
						branch(notEmpty("$siteSIRET"), "3")))
						.append("default", "4")))
				.append("identifier", new Document("$switch", new Document("branches", asList(
						branch("$oldOk", tail("$oldId")),
						branch(notEmpty("$siteFINESS"), "$siteFINESS"),
						branch(notEmpty("$siteSIRET"), "$siteSIRET")))
						.append("default", tail("$technicalId"))))
				.append("hasCommune", notEmpty("$communeCode"))));
		p.add(new Document("$match", new Document("identifier", new Document("$ne", ""))));
		// une structure par type + identifiant + SIRET + FINESS EJ + code postal : on ne fusionne que des variantes
		// qui ne diffèrent que par la raison sociale, le code commune, le secteur, le SIREN ou le
		// structureTechnicalId (doublons C/R) ; on affiche la plus fréquente (ordre total : jamais de hasard)
		p.add(new Document("$sort", new Document("n", -1).append("hasCommune", -1).append("legalCommercialName", 1)
				.append("technicalId", 1).append("siteFINESS", 1).append("communeCode", 1)
				.append("activitySectorCode", 1).append("oldId", 1).append("siteSIREN", 1)));
		p.add(new Document("$group", new Document("_id", new Document("$concat", asList("$identifierType", "|",
				"$identifier", "|", "$siteSIRET", "|", "$legalEstablishmentFINESS", "|", "$postalCode")))
				.append("w", new Document("$first", "$$ROOT"))
				.append("nbSituations", new Document("$sum", "$n"))
				.append("siren", new Document("$max", "$siteSIREN"))
				.append("finess", new Document("$addToSet", "$siteFINESS"))));
		p.add(new Document("$replaceWith", new Document()
				.append("_id", "$_id")
				.append("structureTechnicalId", "$w.technicalId")
				.append("identifierType", "$w.identifierType")
				.append("identifier", "$w.identifier")
				.append("typeRank", new Document("$toInt", "$w.identifierType"))
				.append("ids", new Document("$filter", new Document("input", new Document("$setUnion", asList("$finess",
						asList("$w.siteSIRET", "$siren", "$w.legalEstablishmentFINESS", "$w.identifier"))))
						.append("cond", new Document("$ne", asList("$$this", "")))))
				.append("siteFINESS", "$w.siteFINESS")
				.append("siteSIRET", "$w.siteSIRET")
				.append("siteSIREN", "$siren")
				.append("legalEstablishmentFINESS", "$w.legalEstablishmentFINESS")
				.append("legalCommercialName", "$w.legalCommercialName")
				.append("postalCode", "$w.postalCode")
				.append("communeCode", "$w.communeCode")
				.append("activitySectorCode", "$w.activitySectorCode")
				.append("nbSituations", "$nbSituations")
				.append("builtAt", "$$NOW")));
		p.add(new Document("$out", PmStructure.COLLECTION));
		return p;
	}

	/** Champ texte nettoyé : absent ou null → "", espaces retirés. */
	private static Document str(String field) {
		return new Document("$trim", new Document("input",
				new Document("$toString", new Document("$ifNull", asList(field, "")))));
	}

	private static Document notEmpty(String field) {
		return new Document("$ne", asList(field, ""));
	}

	/** La chaîne sans son premier caractère. */
	private static Document tail(String field) {
		return new Document("$substrCP", asList(field, 1,
				new Document("$subtract", asList(new Document("$strLenCP", field), 1))));
	}

	private static Document branch(Object caseExpr, Object then) {
		return new Document("case", caseExpr).append("then", then);
	}
}

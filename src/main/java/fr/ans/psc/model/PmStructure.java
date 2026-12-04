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
package fr.ans.psc.model;

import java.util.Date;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Document de la collection {@code structure} : une structure (personne morale) par type + identifiant +
 * SIRET site + FINESS EJ + code postal, reconstruite depuis {@code ps} par
 * {@link fr.ans.psc.service.StructureIndexService}.
 */
@Data
@NoArgsConstructor
@Document(collection = PmStructure.COLLECTION)
public class PmStructure {

	public static final String COLLECTION = "structure";

	/** Clé : type|identifiant|SIRET site|FINESS EJ|code postal. */
	@Id
	@JsonIgnore
	private String id;

	/** structureTechnicalId de la variante affichée (F…, C…, R…). */
	@JsonProperty("structureTechnicalId")
	private String structureTechnicalId;

	/** 1 FINESS, 3 SIRET, 4 RPPS rang. */
	@JsonProperty("identifierType")
	private String identifierType;

	@JsonProperty("identifier")
	private String identifier;

	/** identifierType en entier, pour le tri FINESS › SIRET › RPPS rang. */
	@JsonIgnore
	private Integer typeRank;

	/** Identifiants de la structure (et des variantes fusionnées), pour GET /v2/structure. */
	@JsonIgnore
	private List<String> ids;

	@JsonProperty("siteFINESS")
	private String siteFINESS;

	@JsonProperty("siteSIRET")
	private String siteSIRET;

	@JsonProperty("siteSIREN")
	private String siteSIREN;

	@JsonProperty("legalEstablishmentFINESS")
	private String legalEstablishmentFINESS;

	@JsonProperty("legalCommercialName")
	private String legalCommercialName;

	@JsonProperty("postalCode")
	private String postalCode;

	@JsonProperty("communeCode")
	private String communeCode;

	@JsonProperty("activitySectorCode")
	private String activitySectorCode;

	@JsonProperty("nbSituations")
	private Integer nbSituations;

	@JsonIgnore
	private Date builtAt;
}

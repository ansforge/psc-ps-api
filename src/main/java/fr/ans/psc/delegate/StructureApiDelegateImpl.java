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
package fr.ans.psc.delegate;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import fr.ans.psc.api.StructureApiDelegate;
import fr.ans.psc.model.PmStructure;
import fr.ans.psc.service.StructureIndexService;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class StructureApiDelegateImpl implements StructureApiDelegate {

	private final StructureIndexService structureIndexService;

	public StructureApiDelegateImpl(StructureIndexService structureIndexService) {
		this.structureIndexService = structureIndexService;
	}

	@Override
	public ResponseEntity<List<PmStructure>> getStructureByIdentifier(String identifier, Integer limit) {
		log.debug("getStructureByIdentifier identifier={} limit={}", identifier, limit);
		if (identifier == null || identifier.isBlank()) {
			return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
		}
		return ResponseEntity.ok(structureIndexService.findByIdentifier(identifier, limit));
	}

	@Override
	public ResponseEntity<List<PmStructure>> searchStructureByName(String legalCommercialName,
			String activitySectorCode, String postalCode, Integer limit) {
		log.debug("searchStructureByName legalCommercialName={} activitySectorCode={} postalCode={} limit={}",
				legalCommercialName, activitySectorCode, postalCode, limit);
		if (legalCommercialName == null || legalCommercialName.isBlank()) {
			return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
		}
		return ResponseEntity.ok(
				structureIndexService.searchByName(legalCommercialName, activitySectorCode, postalCode, limit));
	}

	@Override
	public ResponseEntity<Void> rebuildStructureIndex() {
		if (structureIndexService.triggerRebuild()) {
			log.info("Reconstruction de la collection structure lancée");
			return new ResponseEntity<>(HttpStatus.ACCEPTED);
		}
		log.warn("Reconstruction de la collection structure déjà en cours, demande ignorée");
		return new ResponseEntity<>(HttpStatus.CONFLICT);
	}
}

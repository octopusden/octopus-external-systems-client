package org.octopusden.octopus.infrastructure.teamcity.client.dto

import com.fasterxml.jackson.annotation.JsonCreator

/**
 * [description] is declared in the body, not in the primary constructor, to keep the 2.1 binary API
 * (constructor, `copy` and `componentN` signatures). It is therefore not part of
 * `equals`/`hashCode`/`toString`/`copy`/`componentN`.
 */
data class TeamcityProject(
    val id: String,
    val name: String,
    val parentProjectId: String? = null,
//    val parentProjectName: String? = null,
    val archived: Boolean? = null,
//    val virtual: Boolean? = null,
    val href: String,
    val webUrl: String,
    val parentProject: TeamcityProject? = null,
//    val defaultTemplate: TeamcityBuildType? = null,
    val buildTypes: TeamcityBuildTypes? = null,
    val templates: TeamcityBuildTypes? = null,
    val parameters: TeamcityProperties? = null,
//    val vcsRoots: TeamcityVcsRoots? = null,
//    val projectFeatures: TeamcityProjectFeatures? = null,
    val projects: TeamcityProjects? = null,
) {
    var description: String? = null
        private set

    @JsonCreator
    constructor(
        id: String,
        name: String,
        parentProjectId: String?,
        archived: Boolean?,
        href: String,
        webUrl: String,
        parentProject: TeamcityProject?,
        buildTypes: TeamcityBuildTypes?,
        templates: TeamcityBuildTypes?,
        parameters: TeamcityProperties?,
        projects: TeamcityProjects?,
        description: String?,
    ) : this(
        id,
        name,
        parentProjectId,
        archived,
        href,
        webUrl,
        parentProject,
        buildTypes,
        templates,
        parameters,
        projects,
    ) {
        this.description = description
    }
}

# FP-KurationServices

Actor internals for biodiversity data quality control used in FP-Akka and in Kurator-FP-Validation.  

See: http://wiki.datakurator.org/wiki/FP-Akka_User_Documentation 

doi:10.5281/zenodo.3533267

[![DOI](https://zenodo.org/badge/DOI/10.5281/zenodo.3533267.svg)](https://doi.org/10.5281/zenodo.3533267)


# Version 2.0.0 (in development)

Version 2.0.0, in development as 2.0.0-SNAPSHOT and not yet released, brings the library up to date: Java 17, current releases of its dependencies, and the
current releases of the FilteredPush and Kurator libraries it builds on (kurator-ffdq 4, ffdq-api 3,
event_date_qc 3.2, sci_name_qc 1.3, geo_ref_qc 2.2).  Services whose remote back ends are gone were removed,
and the others moved to the current interfaces of their back ends.  It is not a drop-in replacement for 1.x:

* Names are checked against the [Global Names verifier](https://verifier.globalnames.org/) (and parsed with the
  Global Names parser) in place of the retired Global Names resolver and Global Names Index.  The IPNI service
  queries the [IPNI API](https://www.ipni.org/api/1/), failing over to the IPNI names held by the Global Names
  verifier; the Index Fungorum service queries the Index Fungorum web service (with HTTP GET), failing over to
  the Index Fungorum names held by the Global Names verifier; the Catalogue of Life service uses
  the ChecklistBank API (through sci_name_qc), the WoRMS service the WoRMS REST API.  Without an authorship,
  a name the Global Names verifier finds in more than one kingdom (a hemihomonym) is not resolved to one of them.
* Names are parsed with the GBIF name parser 3.x.  The name tools in `edu.harvard.mcz.nametools` come from sci_name_qc.
* GeoLocate is queried through its GeoJSON web service; the coastline, country and primary division
  shapefiles and `GEOUtil` come from geo_ref_qc.
* `DateValidator` returns ffdq-api `DQResponse` results, grouped by curation stage in a `DateFragment`.
  For the BDQ Tests of the Event terms, see event_date_qc.
* `InternalDateValidationService` uses java.time (and event_date_qc's `LocalDateInterval`) in place of Joda-Time,
  and looks collectors up in the Harvard University Herbaria botanist database only.
* `ExternalDateValidationService` is kept, but makes no assessment: the occurrence records it compared with
  (MongoDB and Solr at the University of Florida) are gone.  Its class documentation describes what it did,
  as a basis for rebuilding it.
* Removed: `FPQuery`, `CountryLookup`,
  `DegreeWithPrecision`, the local `GEOUtil` and nametools copies, `ZooBankNomenclaturalAct`, the SOAP client stubs
  (GeoLocate, Index Fungorum, WoRMS), and the `SpecimenRecord(StarRecord)` constructor.

# To Build

Requires Java 17 or later and Maven 3.9.

    mvn clean install

Tests are separated into those that can be run offline (`*Test`, run by `mvn test` and `mvn package`) and
those that need the remote services (`*IT`: GBIF, WoRMS, the Catalogue of Life through ChecklistBank, the
Global Names verifier, GeoLocate, the Harvard University Herbaria botanist database), run in the
integration-test phase of `mvn install` and `mvn deploy`.  Their expectations depend on the current content
of those services.  To build offline, use `mvn install -DskipTests`.

# Include using maven

The latest release, 1.1.8, is available in Maven Central:

    <dependency>
        <groupId>org.filteredpush</groupId>
        <artifactId>FP-KurationServices</artifactId>
        <version>1.1.8</version>
    </dependency>

Version 2.0.0 is not yet released: build and install 2.0.0-SNAPSHOT locally (`mvn clean install`) to use it.

# Developer deployment

Releases and snapshots are published to Maven Central through the [Sonatype Central Portal](https://central.sonatype.com/),
with the `central-publishing-maven-plugin`.  Deploying needs a Central Portal user token for the `org.filteredpush` namespace,
in a `<server>` with the id `central` in `~/.m2/settings.xml`, and, for releases, a GPG key to sign the artifacts.

To deploy a snapshot (the version in pom.xml ends in -SNAPSHOT) to https://central.sonatype.com/repository/maven-snapshots/:

    mvn clean deploy

To deploy a release, set the version in pom.xml to a non-snapshot version, then deploy with the release profile,
which adds signing and uploads the release to the Central Portal:

    mvn clean deploy -P release

The upload is validated but not published automatically.  Log in to the Central Portal, check the deployment under
[Deployments](https://central.sonatype.com/publishing/deployments), and publish it.

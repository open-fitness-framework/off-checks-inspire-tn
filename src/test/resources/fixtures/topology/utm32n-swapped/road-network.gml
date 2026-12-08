<?xml version="1.0" encoding="UTF-8"?>
<wfs:FeatureCollection xmlns:wfs="http://www.opengis.net/wfs/2.0" xmlns:gml="http://www.opengis.net/gml/3.2"
    xmlns:tn-ro="http://inspire.ec.europa.eu/schemas/tn-ro/4.0" xmlns:tn="http://inspire.ec.europa.eu/schemas/tn/4.0"
    xmlns:net="http://inspire.ec.europa.eu/schemas/net/4.0" xmlns:base="http://inspire.ec.europa.eu/schemas/base/3.3"
    xmlns:xlink="http://www.w3.org/1999/xlink" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    timeStamp="2026-01-01T00:00:00Z" numberMatched="unknown" numberReturned="unknown">
  <wfs:member>
    <tn-ro:RoadNetwork gml:id="RoadNetwork_1">
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadNetwork_1</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:geographicalName xsi:nil="true" nilReason="other:unpopulated"/>
    </tn-ro:RoadNetwork>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadLink gml:id="RoadLink_1">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadLink_1</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:inNetwork xlink:href="#RoadNetwork_1"/>
      <net:centrelineGeometry>
        <gml:LineString gml:id="RoadLink_1_geom" srsName="http://www.opengis.net/def/crs/EPSG/0/25832">
          <gml:posList>500000.0 5540000.0 507000.0 5551000.0</gml:posList>
        </gml:LineString>
      </net:centrelineGeometry>
      <net:fictitious>false</net:fictitious>
      <net:endNode xlink:href="#RoadNode_2"/>
      <net:startNode xlink:href="#RoadNode_1"/>
      <tn:validFrom xsi:nil="true" nilReason="other:unpopulated"/>
    </tn-ro:RoadLink>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadLink gml:id="RoadLink_2">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadLink_2</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:inNetwork xlink:href="#RoadNetwork_1"/>
      <net:centrelineGeometry>
        <gml:LineString gml:id="RoadLink_2_geom" srsName="http://www.opengis.net/def/crs/EPSG/0/25832">
          <gml:posList>514000.0 5562000.0 507000.0 5551000.0</gml:posList>
        </gml:LineString>
      </net:centrelineGeometry>
      <net:fictitious>false</net:fictitious>
      <net:endNode xlink:href="#RoadNode_3"/>
      <net:startNode xlink:href="#RoadNode_2"/>
      <tn:validFrom xsi:nil="true" nilReason="other:unpopulated"/>
    </tn-ro:RoadLink>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadNode gml:id="RoadNode_1">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadNode_1</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:inNetwork xlink:href="#RoadNetwork_1"/>
      <net:geometry>
        <gml:Point gml:id="RoadNode_1_geom" srsName="http://www.opengis.net/def/crs/EPSG/0/25832">
          <gml:pos>500000.0 5540000.0</gml:pos>
        </gml:Point>
      </net:geometry>
      <tn:validFrom xsi:nil="true" nilReason="other:unpopulated"/>
      <tn-ro:formOfRoadNode xlink:href="http://inspire.ec.europa.eu/codelist/FormOfRoadNodeValue/junction"/>
    </tn-ro:RoadNode>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadNode gml:id="RoadNode_2">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadNode_2</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:inNetwork xlink:href="#RoadNetwork_1"/>
      <net:geometry>
        <gml:Point gml:id="RoadNode_2_geom" srsName="http://www.opengis.net/def/crs/EPSG/0/25832">
          <gml:pos>507000.0 5551000.0</gml:pos>
        </gml:Point>
      </net:geometry>
      <tn:validFrom xsi:nil="true" nilReason="other:unpopulated"/>
      <tn-ro:formOfRoadNode xlink:href="http://inspire.ec.europa.eu/codelist/FormOfRoadNodeValue/junction"/>
    </tn-ro:RoadNode>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadNode gml:id="RoadNode_3">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadNode_3</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:inNetwork xlink:href="#RoadNetwork_1"/>
      <net:geometry>
        <gml:Point gml:id="RoadNode_3_geom" srsName="http://www.opengis.net/def/crs/EPSG/0/25832">
          <gml:pos>514000.0 5562000.0</gml:pos>
        </gml:Point>
      </net:geometry>
      <tn:validFrom xsi:nil="true" nilReason="other:unpopulated"/>
      <tn-ro:formOfRoadNode xlink:href="http://inspire.ec.europa.eu/codelist/FormOfRoadNodeValue/junction"/>
    </tn-ro:RoadNode>
  </wfs:member>
  <wfs:member>
    <tn-ro:FormOfWay gml:id="FormOfWay_1">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>FormOfWay_1</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:networkRef>
        <net:NetworkReference>
          <net:element xlink:href="#RoadLink_1"/>
        </net:NetworkReference>
      </net:networkRef>
      <tn-ro:formOfWay xlink:href="http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway"/>
    </tn-ro:FormOfWay>
  </wfs:member>
  <wfs:member>
    <tn-ro:FormOfWay gml:id="FormOfWay_2">
      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>
      <net:inspireId>
        <base:Identifier>
          <base:localId>FormOfWay_2</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:networkRef>
        <net:NetworkReference>
          <net:element xlink:href="#RoadNode_3"/>
        </net:NetworkReference>
      </net:networkRef>
      <tn-ro:formOfWay xlink:href="http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway"/>
    </tn-ro:FormOfWay>
  </wfs:member>
</wfs:FeatureCollection>

<?xml version="1.0" encoding="UTF-8"?>
<wfs:FeatureCollection xmlns:wfs="http://www.opengis.net/wfs/2.0" xmlns:gml="http://www.opengis.net/gml/3.2"
    xmlns:tn-ro="http://inspire.ec.europa.eu/schemas/tn-ro/4.0" xmlns:net="http://inspire.ec.europa.eu/schemas/net/4.0"
    xmlns:base="http://inspire.ec.europa.eu/schemas/base/3.3" xmlns:xlink="http://www.w3.org/1999/xlink"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
  <wfs:member>
    <tn-ro:RoadLink gml:id="RoadLink_1">
      <gml:identifier codeSpace="http://data.example.org/tn">RoadLink_1</gml:identifier>
      <net:inspireId>
        <base:Identifier>
          <base:localId>RoadLink_1</base:localId>
          <base:namespace>https://data.example.org/tn</base:namespace>
        </base:Identifier>
      </net:inspireId>
      <net:beginLifespanVersion xsi:nil="true" nilReason="other:unpopulated"/>
      <net:inNetwork xlink:href="#RoadNetwork_1" xlink:title="Road network"/>
      <net:centrelineGeometry>
        <gml:LineString gml:id="RoadLink_1_geom" srsName="http://www.opengis.net/def/crs/EPSG/0/4258">
          <gml:posList>50.0 8.0 50.1 8.1</gml:posList>
        </gml:LineString>
      </net:centrelineGeometry>
      <net:fictitious>false</net:fictitious>
      <net:startNode xlink:href="#RoadNode_1"/>
      <net:endNode xlink:href="nodes.gml#RoadNode_2"/>
    </tn-ro:RoadLink>
  </wfs:member>
  <wfs:member>
    <tn-ro:FormOfWay gml:id="FormOfWay_1">
      <net:networkRef>
        <net:NetworkReference>
          <net:element xlink:href="#RoadLink_1"/>
        </net:NetworkReference>
      </net:networkRef>
      <tn-ro:formOfWay xlink:href="http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway"/>
      <net:validTo nilReason="unknown"></net:validTo>
    </tn-ro:FormOfWay>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadNode gml:id="RoadNode_1">
      <gml:identifier codeSpace="http://data.example.org/tn">RoadNode_1</gml:identifier>
      <net:geometry><gml:Point gml:id="RoadNode_1_geom"><gml:pos>50.0 8.0</gml:pos></gml:Point></net:geometry>
    </tn-ro:RoadNode>
  </wfs:member>
  <wfs:member>
    <tn-ro:RoadNetwork gml:id="RoadNetwork_1">
      <net:elements xlink:href="https://data.example.org/tn/roads.gml#RoadLink_1"/>
      <net:elements xlink:href="../outside.gml#RoadLink_9"/>
    </tn-ro:RoadNetwork>
  </wfs:member>
</wfs:FeatureCollection>

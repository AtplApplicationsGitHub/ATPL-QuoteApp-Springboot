-- The schema as Hibernate built it, before the platform migration.
--
-- This application had no create script: the tables were made by ddl-auto and every deployment
-- since has run with ddl-auto=validate against a database nobody could rebuild. This file closes
-- that gap. It was produced by checking out the last pre-migration commit (63b4e71), pointing its
-- entities at an empty database with ddl-auto=create, and dumping the result with
-- pg_dump --schema-only. Nothing here was written by hand, which is the point — it is what the
-- entities asked for, not what anyone remembers asking for.
--
-- Read it as history, not as the shape of the service. V2 renames org_id to tenant_id, V3 replaces
-- the customer table with a platform party, and V4 drops the local users: seven of these fifteen
-- tables do not survive to the end of the chain. A fresh database still has to start here, because
-- that is what V2 onwards expect to find.
--
-- The constraint names are Hibernate's generated hashes. They are ugly and they are kept, because
-- a deployed database already has those names and a baseline that invented nicer ones would not
-- match it.
--
-- Unqualified on purpose: Flyway puts its own schema on the search path, so the schema name lives
-- in configuration (spring.flyway.schemas) rather than in this file.


--
-- Name: app_role; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE app_role (
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    role_id uuid NOT NULL,
    updated_by uuid,
    description character varying(255),
    role_name character varying(255) NOT NULL
);

--
-- Name: app_user; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE app_user (
    is_active boolean,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    role_id uuid,
    updated_by uuid,
    user_id uuid NOT NULL,
    email character varying(255),
    full_name character varying(255) NOT NULL,
    password character varying(255) NOT NULL,
    username character varying(255) NOT NULL
);

--
-- Name: currency; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE currency (
    is_default boolean,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    currency_code character varying(10) NOT NULL,
    created_by uuid,
    currency_id uuid NOT NULL,
    org_id uuid NOT NULL,
    updated_by uuid,
    currency_name character varying(100)
);

--
-- Name: customer_details; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE customer_details (
    is_active boolean,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    customer_id uuid NOT NULL,
    org_id uuid NOT NULL,
    updated_by uuid,
    address1 character varying(255),
    address2 character varying(255),
    city character varying(255),
    contact_number character varying(255),
    country character varying(255),
    email_id character varying(255),
    name character varying(255) NOT NULL,
    state_province character varying(255),
    web_url character varying(255)
);

--
-- Name: organization; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE organization (
    is_active boolean,
    subscription_end_date date,
    subscription_start_date date,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    updated_by uuid,
    postal_code character varying(20),
    company_size character varying(50),
    fax character varying(50),
    org_code character varying(50) NOT NULL,
    phone character varying(50),
    subscription_tier character varying(50),
    city character varying(100),
    country character varying(100),
    industry character varying(100),
    state_province character varying(100),
    tax_id character varying(100),
    address1 character varying(255),
    address2 character varying(255),
    email character varying(255),
    notes text,
    org_name character varying(255) NOT NULL,
    website character varying(255)
);

--
-- Name: organization_contact; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE organization_contact (
    is_active boolean,
    is_primary boolean,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    contact_id uuid NOT NULL,
    created_by uuid,
    org_id uuid NOT NULL,
    updated_by uuid,
    office_extension character varying(20),
    salutation character varying(20),
    alternate_mobile character varying(50),
    contact_mobile character varying(50),
    fax_number character varying(50),
    office_desk_number character varying(50),
    department character varying(100),
    designation character varying(100),
    first_name character varying(100),
    last_name character varying(100),
    middle_name character varying(100),
    contact_email character varying(255),
    linkedin_profile character varying(255)
);

--
-- Name: quote_details; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE quote_details (
    item_discount numeric(15,2),
    item_quantity integer NOT NULL,
    item_unit_rate numeric(15,2),
    item_value numeric(15,2),
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    quote_id uuid NOT NULL,
    sl_no uuid NOT NULL,
    updated_by uuid,
    quote_ref character varying(50) NOT NULL,
    item_desc character varying(255)
);

--
-- Name: quote_header; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE quote_header (
    quote_date date NOT NULL,
    total_quantity integer,
    total_value numeric(15,2),
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    currency character varying(10),
    created_by uuid,
    customer_id uuid NOT NULL,
    org_id uuid NOT NULL,
    quote_id uuid NOT NULL,
    updated_by uuid,
    approval_status character varying(20),
    quote_ref character varying(50) NOT NULL,
    approved_by character varying(100),
    submitted_by character varying(100),
    rejection_reason character varying(500)
);

--
-- Name: quote_ref_config; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE quote_ref_config (
    last_reset_date date,
    last_serial integer NOT NULL,
    reset_at_value integer,
    serial_digits integer NOT NULL,
    separator character varying(5) NOT NULL,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    config_id uuid NOT NULL,
    created_by uuid,
    org_id uuid NOT NULL,
    updated_by uuid,
    date_format character varying(20) NOT NULL,
    prefix character varying(20) NOT NULL,
    reset_type character varying(20) NOT NULL,
    suffix character varying(20)
);

--
-- Name: quote_terms_conditions; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE quote_terms_conditions (
    group_order integer,
    term_order integer,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    id uuid NOT NULL,
    org_id uuid NOT NULL,
    quote_id uuid,
    updated_by uuid,
    quote_ref character varying(50),
    group_name character varying(255),
    term_text text
);

--
-- Name: tc_library; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE tc_library (
    sort_order integer,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    term_id uuid NOT NULL,
    type_id uuid,
    updated_by uuid,
    term_text text NOT NULL
);

--
-- Name: tc_template; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE tc_template (
    is_active boolean,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    template_id uuid NOT NULL,
    updated_by uuid,
    template_name character varying(200) NOT NULL
);

--
-- Name: tc_template_item; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE tc_template_item (
    id uuid NOT NULL,
    org_id uuid NOT NULL,
    template_id uuid NOT NULL,
    term_id uuid NOT NULL
);

--
-- Name: tc_type; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE tc_type (
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    org_id uuid NOT NULL,
    type_id uuid NOT NULL,
    updated_by uuid,
    type_name character varying(100) NOT NULL
);

--
-- Name: user_org_access; Type: TABLE; Schema: quotes; Owner: -
--

CREATE TABLE user_org_access (
    is_active boolean,
    created_datetime timestamp(6) without time zone,
    updated_datetime timestamp(6) without time zone,
    created_by uuid,
    id uuid NOT NULL,
    org_id uuid NOT NULL,
    role_id uuid,
    updated_by uuid,
    user_id uuid NOT NULL
);

--
-- Name: app_role app_role_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY app_role
    ADD CONSTRAINT app_role_pkey PRIMARY KEY (role_id);

--
-- Name: app_user app_user_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY app_user
    ADD CONSTRAINT app_user_pkey PRIMARY KEY (user_id);

--
-- Name: currency currency_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY currency
    ADD CONSTRAINT currency_pkey PRIMARY KEY (currency_id);

--
-- Name: customer_details customer_details_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY customer_details
    ADD CONSTRAINT customer_details_pkey PRIMARY KEY (customer_id);

--
-- Name: organization_contact organization_contact_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY organization_contact
    ADD CONSTRAINT organization_contact_pkey PRIMARY KEY (contact_id);

--
-- Name: organization organization_org_code_key; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY organization
    ADD CONSTRAINT organization_org_code_key UNIQUE (org_code);

--
-- Name: organization organization_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY organization
    ADD CONSTRAINT organization_pkey PRIMARY KEY (org_id);

--
-- Name: quote_details quote_details_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_details
    ADD CONSTRAINT quote_details_pkey PRIMARY KEY (sl_no);

--
-- Name: quote_header quote_header_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_header
    ADD CONSTRAINT quote_header_pkey PRIMARY KEY (quote_id);

--
-- Name: quote_ref_config quote_ref_config_org_id_key; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_ref_config
    ADD CONSTRAINT quote_ref_config_org_id_key UNIQUE (org_id);

--
-- Name: quote_ref_config quote_ref_config_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_ref_config
    ADD CONSTRAINT quote_ref_config_pkey PRIMARY KEY (config_id);

--
-- Name: quote_terms_conditions quote_terms_conditions_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_terms_conditions
    ADD CONSTRAINT quote_terms_conditions_pkey PRIMARY KEY (id);

--
-- Name: tc_library tc_library_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_library
    ADD CONSTRAINT tc_library_pkey PRIMARY KEY (term_id);

--
-- Name: tc_template_item tc_template_item_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_template_item
    ADD CONSTRAINT tc_template_item_pkey PRIMARY KEY (id);

--
-- Name: tc_template tc_template_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_template
    ADD CONSTRAINT tc_template_pkey PRIMARY KEY (template_id);

--
-- Name: tc_type tc_type_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_type
    ADD CONSTRAINT tc_type_pkey PRIMARY KEY (type_id);

--
-- Name: user_org_access user_org_access_pkey; Type: CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY user_org_access
    ADD CONSTRAINT user_org_access_pkey PRIMARY KEY (id);

--
-- Name: quote_details fk3bjjwwvmpy6p0adm80k4v8ite; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_details
    ADD CONSTRAINT fk3bjjwwvmpy6p0adm80k4v8ite FOREIGN KEY (quote_id) REFERENCES quote_header(quote_id);

--
-- Name: tc_template_item fk4lelweys3hl9be2j0x1qvclh7; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_template_item
    ADD CONSTRAINT fk4lelweys3hl9be2j0x1qvclh7 FOREIGN KEY (term_id) REFERENCES tc_library(term_id);

--
-- Name: quote_terms_conditions fkbn9wyjqq8tseh42ql6xnkf4x9; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_terms_conditions
    ADD CONSTRAINT fkbn9wyjqq8tseh42ql6xnkf4x9 FOREIGN KEY (quote_id) REFERENCES quote_header(quote_id);

--
-- Name: app_user fkn1w45cvkd2bdpvu78k056mckg; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY app_user
    ADD CONSTRAINT fkn1w45cvkd2bdpvu78k056mckg FOREIGN KEY (role_id) REFERENCES app_role(role_id);

--
-- Name: organization_contact fkom382w7ftmq879koi2l08ui79; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY organization_contact
    ADD CONSTRAINT fkom382w7ftmq879koi2l08ui79 FOREIGN KEY (org_id) REFERENCES organization(org_id);

--
-- Name: tc_library fks15ysibsww6q9vmfjc7c3ju5h; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_library
    ADD CONSTRAINT fks15ysibsww6q9vmfjc7c3ju5h FOREIGN KEY (type_id) REFERENCES tc_type(type_id);

--
-- Name: quote_header fks2celebyrgaenj6a9yj0r77d0; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY quote_header
    ADD CONSTRAINT fks2celebyrgaenj6a9yj0r77d0 FOREIGN KEY (customer_id) REFERENCES customer_details(customer_id);

--
-- Name: tc_template_item fksio1n2u34dt8590fduhuh5gvc; Type: FK CONSTRAINT; Schema: quotes; Owner: -
--

ALTER TABLE ONLY tc_template_item
    ADD CONSTRAINT fksio1n2u34dt8590fduhuh5gvc FOREIGN KEY (template_id) REFERENCES tc_template(template_id);

